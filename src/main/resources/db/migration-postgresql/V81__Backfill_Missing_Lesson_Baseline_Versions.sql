-- Backfill a baseline CMS version for lessons that have none.
--
-- V68 captured the 30 lessons that existed when the lesson CMS was created.
-- Lessons added afterwards by the lesson importer (for example les-30 and
-- les-31) never received a lesson_versions row, but the admin lesson list and
-- editor require one for every lesson, so the whole admin list failed with
-- "Published lesson version is missing for lesson <id>".
--
-- This migration is additive and idempotent:
--   * it only inserts version 1 for lessons that have no version at all;
--   * existing versions are never read, changed or deleted (history stays
--     immutable);
--   * the document has the same shape as the V68 baseline, without the
--     bullet-point fields removed in V76, and keeps each page's image asset.


INSERT INTO lesson_versions (
    lesson_id,
    version_number,
    document,
    source,
    change_note,
    published_by_user_id,
    published_at
)
SELECT
    l.id,
    1,

    jsonb_build_object(
        'schemaVersion', 1,

        'lesson',
        jsonb_build_object(
            'lessonCode', l.lesson_code,

            'title',
            jsonb_build_object(
                'ar', l.title_ar,
                'nl', l.title_nl,
                'fr', l.title_fr,
                'en', l.title_en
            ),

            'description',
            jsonb_build_object(
                'ar', l.description_ar,
                'nl', l.description_nl,
                'fr', l.description_fr,
                'en', l.description_en
            ),

            'icon', l.icon,
            'displayOrder', l.display_order,
            'estimatedMinutes', l.estimated_minutes,
            'isActive', l.is_active
        ),

        'pages',
        COALESCE(
            (
                SELECT jsonb_agg(
                    jsonb_build_object(
                        'pageNumber', p.page_number,

                        'title',
                        jsonb_build_object(
                            'ar', p.title_ar,
                            'nl', p.title_nl,
                            'fr', p.title_fr,
                            'en', p.title_en
                        ),

                        'content',
                        jsonb_build_object(
                            'ar', p.content_ar,
                            'nl', p.content_nl,
                            'fr', p.content_fr,
                            'en', p.content_en
                        ),

                        'imageAssetId', p.image_asset_id
                    )
                    ORDER BY p.page_number
                )
                FROM lesson_pages p
                WHERE p.lesson_id = l.id
            ),
            '[]'::jsonb
        ),

        'structuredSections',
        '[]'::jsonb,

        'seo',
        jsonb_build_object(
            'ar', '{}'::jsonb,
            'nl', '{}'::jsonb,
            'fr', '{}'::jsonb,
            'en', '{}'::jsonb
        ),

        'media',
        '[]'::jsonb,

        'categoryLinks',
        '[]'::jsonb
    ),

    'BASELINE',
    'Backfilled published lesson baseline',
    NULL,
    COALESCE(
        l.updated_at AT TIME ZONE 'UTC',
        l.created_at AT TIME ZONE 'UTC',
        CURRENT_TIMESTAMP
    )

FROM lessons l

WHERE NOT EXISTS (
    SELECT 1
    FROM lesson_versions v
    WHERE v.lesson_id = l.id
)

ON CONFLICT (lesson_id, version_number)
DO NOTHING;


DO $$
DECLARE
    missing_count INTEGER;
BEGIN
    SELECT COUNT(*)
      INTO missing_count
      FROM lessons l
     WHERE NOT EXISTS (
        SELECT 1
        FROM lesson_versions v
        WHERE v.lesson_id = l.id
     );

    IF missing_count <> 0 THEN
        RAISE EXCEPTION
            'Lesson baseline backfill incomplete: % lessons still have no version',
            missing_count;
    END IF;
END;
$$;
