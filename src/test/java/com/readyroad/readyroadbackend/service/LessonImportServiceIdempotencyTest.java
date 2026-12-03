package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;
import com.readyroad.readyroadbackend.domain.entity.LessonVersion;
import com.readyroad.readyroadbackend.domain.enums.LessonVersionSource;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonImportServiceIdempotencyTest {

    @Mock
    private LessonRepository lessonRepository;

    @Mock
    private LessonVersionRepository versionRepository;

    private final Map<String, Lesson> storedLessons = new LinkedHashMap<>();
    private final Map<Long, LessonVersion> storedVersions = new LinkedHashMap<>();
    private long nextLessonId = 1;
    private LessonImportService lessonImportService;

    @BeforeEach
    void setUp() {
        lessonImportService = new LessonImportService(lessonRepository, versionRepository, new ObjectMapper());
        when(lessonRepository.findByLessonCode(any())).thenAnswer(invocation ->
                Optional.ofNullable(storedLessons.get(invocation.getArgument(0))));
        when(lessonRepository.saveAndFlush(any(Lesson.class))).thenAnswer(invocation -> {
            Lesson lesson = invocation.getArgument(0);
            if (lesson.getId() == null) {
                ReflectionTestUtils.setField(lesson, "id", nextLessonId++);
            }
            storedLessons.put(lesson.getLessonCode(), lesson);
            return lesson;
        });
        when(versionRepository.findTopByLesson_IdOrderByVersionNumberDesc(any())).thenAnswer(invocation ->
                Optional.ofNullable(storedVersions.get(invocation.<Long>getArgument(0))));
        when(versionRepository.saveAndFlush(any(LessonVersion.class))).thenAnswer(invocation -> {
            LessonVersion version = invocation.getArgument(0);
            storedVersions.put(version.getLesson().getId(), version);
            return version;
        });
    }

    @Test
    void importStoresABaselineCmsVersionForEveryLessonThatHasNone() {
        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.values()).allSatisfy(version -> {
            assertThat(version.getVersionNumber()).isEqualTo(1);
            assertThat(version.getSource()).isEqualTo(LessonVersionSource.BASELINE);
            assertThat(version.getDocument().path("lesson").path("lessonCode").asText())
                    .isEqualTo(version.getLesson().getLessonCode());
            assertThat(version.getDocument().path("pages").size())
                    .isEqualTo(version.getLesson().getPages().size());
        });
        assertThat(storedVersions.values().stream()
                .map(version -> version.getLesson().getLessonCode()))
                .contains("les-30", "les-31");
    }

    @Test
    void importDoesNotAddOrReplaceVersionsThatAlreadyExist() {
        lessonImportService.importFromClasspath();
        LessonVersion before = storedVersions.get(storedLessons.get("les-30").getId());

        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.get(storedLessons.get("les-30").getId())).isSameAs(before);
        org.mockito.Mockito.verify(versionRepository, org.mockito.Mockito.times(32))
                .saveAndFlush(any(LessonVersion.class));
    }

    @Test
    void importHealsAnExistingLessonThatLostItsVersionWithoutTouchingOthers() {
        lessonImportService.importFromClasspath();
        Long lessonId = storedLessons.get("les-31").getId();
        storedVersions.remove(lessonId);

        lessonImportService.importFromClasspath();

        assertThat(storedVersions).hasSize(32);
        assertThat(storedVersions.get(lessonId).getVersionNumber()).isEqualTo(1);
    }

    @Test
    void baselineDocumentMatchesTheCmsShapeAndKeepsPageImages() {
        lessonImportService.importFromClasspath();
        Lesson lesson = storedLessons.get("les-0");
        var imageAsset = org.mockito.Mockito.mock(
                com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset.class);
        when(imageAsset.getId()).thenReturn(77L);
        lesson.getPages().get(0).setImageAsset(imageAsset);

        var document = LessonBaselineDocumentFactory.create(new ObjectMapper(), lesson);

        assertThat(document.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(document.path("lesson").path("title").path("en").asText())
                .isEqualTo(lesson.getTitleEn());
        assertThat(document.path("pages").get(0).path("imageAssetId").asLong()).isEqualTo(77L);
        assertThat(document.path("pages").get(0).has("bulletPointsRaw")).isFalse();
        assertThat(document.path("structuredSections")).isEmpty();
        assertThat(document.path("media")).isEmpty();
        assertThat(document.path("categoryLinks")).isEmpty();
        assertThat(document.path("seo").has("ar")).isTrue();
    }

    @Test
    void identicalCanonicalImportIsSkippedWithoutRebuildingLessons() {
        var firstImport = lessonImportService.importFromClasspath();
        var secondImport = lessonImportService.importFromClasspath();

        assertThat(firstImport.created()).isEqualTo(32);
        assertThat(secondImport.created()).isZero();
        assertThat(secondImport.updated()).isZero();
        assertThat(secondImport.skipped()).isEqualTo(32);
        assertThat(secondImport.errors()).isEmpty();
    }

    @Test
    void canonicalImportRestoresTheApprovedVehicleTechnologyTitleAndKeepsItOnRestart() {
        lessonImportService.importFromClasspath();
        Lesson mechanics = storedLessons.get("les-31");
        assertThat(mechanics.getTitleAr()).isEqualTo("الإطارات والفرامل وتقنيات السيارة لرخصة القيادة B");
        mechanics.setTitleAr("أساسيات تكنولوجيا السيارة");

        var repaired = lessonImportService.importFromClasspath();
        var restarted = lessonImportService.importFromClasspath();

        assertThat(repaired.updated()).isOne();
        assertThat(repaired.skipped()).isEqualTo(31);
        assertThat(storedLessons.get("les-31").getTitleAr()).isEqualTo("الإطارات والفرامل وتقنيات السيارة لرخصة القيادة B");
        assertThat(restarted.updated()).isZero();
        assertThat(restarted.skipped()).isEqualTo(32);
    }

    @Test
    void canonicalImportPreservesExistingPageMediaWhenContentChanges() {
        lessonImportService.importFromClasspath();
        Lesson lesson = storedLessons.get("les-0");
        LessonPage page = lesson.getPages().get(0);
        var imageAsset = org.mockito.Mockito.mock(
                com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset.class);
        page.setImageAsset(imageAsset);
        page.setContentEn("stale content");

        lessonImportService.importFromClasspath();

        assertThat(storedLessons.get("les-0").getPages().get(0).getImageAsset())
                .isSameAs(imageAsset);
    }
}
