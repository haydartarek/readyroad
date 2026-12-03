package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;

import java.util.Comparator;
import java.util.List;

/**
 * Builds the CMS "version 1" document of a lesson from its current published
 * rows. The shape mirrors the SQL baseline in migration V68/V81 so a lesson
 * that was created outside the CMS (for example by the lesson importer) can be
 * opened, edited and published like any other lesson.
 */
final class LessonBaselineDocumentFactory {

    private LessonBaselineDocumentFactory() {
    }

    static ObjectNode create(ObjectMapper objectMapper, Lesson lesson) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("schemaVersion", 1);

        ObjectNode lessonNode = root.putObject("lesson");
        lessonNode.put("lessonCode", lesson.getLessonCode());
        putLanguages(lessonNode.putObject("title"),
                lesson.getTitleAr(), lesson.getTitleNl(), lesson.getTitleFr(), lesson.getTitleEn());
        putLanguages(lessonNode.putObject("description"),
                lesson.getDescriptionAr(), lesson.getDescriptionNl(),
                lesson.getDescriptionFr(), lesson.getDescriptionEn());
        lessonNode.put("icon", lesson.getIcon());
        lessonNode.put("displayOrder", lesson.getDisplayOrder());
        lessonNode.put("estimatedMinutes", lesson.getEstimatedMinutes());
        lessonNode.put("isActive", Boolean.TRUE.equals(lesson.getIsActive()));

        ArrayNode pages = root.putArray("pages");
        List<LessonPage> sortedPages = lesson.getPages().stream()
                .sorted(Comparator.comparing(LessonPage::getPageNumber))
                .toList();

        for (LessonPage page : sortedPages) {
            ObjectNode pageNode = pages.addObject();
            pageNode.put("pageNumber", page.getPageNumber());
            putLanguages(pageNode.putObject("title"),
                    page.getTitleAr(), page.getTitleNl(), page.getTitleFr(), page.getTitleEn());
            putLanguages(pageNode.putObject("content"),
                    page.getContentAr(), page.getContentNl(), page.getContentFr(), page.getContentEn());

            if (page.getImageAsset() != null && page.getImageAsset().getId() != null) {
                pageNode.put("imageAssetId", page.getImageAsset().getId());
            } else {
                pageNode.putNull("imageAssetId");
            }
        }

        root.putArray("structuredSections");

        ObjectNode seo = root.putObject("seo");
        seo.putObject("ar");
        seo.putObject("nl");
        seo.putObject("fr");
        seo.putObject("en");

        root.putArray("media");
        root.putArray("categoryLinks");

        return root;
    }

    private static void putLanguages(
            ObjectNode node, String ar, String nl, String fr, String en) {
        node.put("ar", ar);
        node.put("nl", nl);
        node.put("fr", fr);
        node.put("en", en);
    }
}
