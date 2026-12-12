-- MySQL 8+. Select the intended application schema with a read-only account.
-- Compatible with the historical schema before changeset 51. No row identifiers or codes are returned.
SET TRANSACTION ISOLATION LEVEL REPEATABLE READ;
START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY;

SELECT COUNT(*) AS total_rows,
       COUNT(invite_code) AS non_null_codes,
       COUNT(CASE WHEN CHAR_LENGTH(invite_code) > 0 THEN 1 END) AS nonempty_codes,
       COUNT(CASE WHEN invite_code IS NULL THEN 1 END) AS null_codes,
       COUNT(CASE WHEN CHAR_LENGTH(invite_code) = 0 THEN 1 END) AS empty_codes,
       COUNT(CASE WHEN CHAR_LENGTH(invite_code) > 0
                       AND NOT REGEXP_LIKE(invite_code, '[^[:space:]]', 'c') THEN 1 END) AS whitespace_only_codes
FROM user_ai;

SELECT deleted, code_format, COUNT(*) AS rows_in_format
FROM (
    SELECT deleted,
           CASE
               WHEN invite_code IS NULL THEN 'NULL_CODE'
               WHEN CHAR_LENGTH(invite_code) = 0 THEN 'EMPTY_CODE'
               WHEN NOT REGEXP_LIKE(invite_code, '[^[:space:]]', 'c') THEN 'WHITESPACE'
               WHEN CHAR_LENGTH(invite_code) = 14 AND ASCII(invite_code) = 82
                    AND NOT REGEXP_LIKE(SUBSTRING(invite_code, 2), '[^23456789ABCDEFGHJKLMNPQRSTUVWXYZ]', 'c')
                   THEN 'R1_FORMAT_UNCONFIRMED'
               WHEN CHAR_LENGTH(invite_code) BETWEEN 7 AND 14
                    AND NOT REGEXP_LIKE(invite_code, '[^0-9A-Fa-f]', 'c') THEN 'HISTORICAL_HEX'
               WHEN CHAR_LENGTH(invite_code) BETWEEN 2 AND 14 AND ASCII(invite_code) = 77
                    AND NOT REGEXP_LIKE(SUBSTRING(invite_code, 2), '[^0-9A-Z]', 'c') THEN 'OLD_M'
               ELSE 'OTHER'
           END AS code_format
    FROM user_ai
) formats GROUP BY deleted, code_format ORDER BY deleted, code_format;

-- Use the invite_code column's own collation, as a MySQL full-column unique index does.
SELECT COUNT(*) AS duplicate_code_groups, COALESCE(SUM(group_size), 0) AS rows_in_duplicate_groups
FROM (
    SELECT COUNT(*) AS group_size FROM user_ai WHERE invite_code IS NOT NULL
    GROUP BY invite_code HAVING COUNT(*) > 1
) duplicates;

SELECT a.deleted,
       COUNT(*) AS user_ai_rows,
       COUNT(CASE WHEN a.inviter_user_id <> 0 THEN 1 END) AS relations,
       COUNT(CASE WHEN a.inviter_user_id = a.user_id AND a.inviter_user_id <> 0 THEN 1 END) AS self_invites,
       COUNT(CASE WHEN a.inviter_user_id <> 0 AND (
           NOT EXISTS (SELECT 1 FROM user u WHERE u.id = a.inviter_user_id AND u.deleted = 0)
           OR NOT EXISTS (SELECT 1 FROM user_ai p WHERE p.user_id = a.inviter_user_id AND p.deleted = 0)
       ) THEN 1 END) AS missing_or_inactive_inviters
FROM user_ai a GROUP BY a.deleted ORDER BY a.deleted;

SELECT COUNT(*) AS active_accounts_with_multiple_ai_rows, COALESCE(SUM(n), 0) AS rows_in_groups
FROM (
    SELECT COUNT(*) AS n FROM user_ai WHERE deleted = 0 GROUP BY user_id HAVING COUNT(*) > 1
) duplicates;

SELECT COUNT(*) AS active_invitees_with_multiple_relations,
       COALESCE(SUM(n), 0) AS rows_in_groups,
       COALESCE(SUM(n - distinct_inviters), 0) AS repeated_same_inviter_rows
FROM (
    SELECT COUNT(*) AS n, COUNT(DISTINCT inviter_user_id) AS distinct_inviters
    FROM user_ai WHERE deleted = 0 AND inviter_user_id <> 0 GROUP BY user_id HAVING COUNT(*) > 1
) duplicates;

SELECT COUNT(*) AS active_accounts_missing_user_ai
FROM user u WHERE u.deleted = 0
  AND NOT EXISTS (SELECT 1 FROM user_ai a WHERE a.user_id = u.id AND a.deleted = 0);

SELECT COUNT(*) AS active_rows_with_count_difference,
       COUNT(CASE WHEN a.invite_num > COALESCE(r.active_relations, 0) THEN 1 END) AS above_current_count,
       COUNT(CASE WHEN a.invite_num < COALESCE(r.active_relations, 0) THEN 1 END) AS below_current_count
FROM user_ai a LEFT JOIN (
    SELECT inviter_user_id, COUNT(*) AS active_relations
    FROM user_ai WHERE deleted = 0 AND inviter_user_id <> 0 GROUP BY inviter_user_id
) r ON r.inviter_user_id = a.user_id
WHERE a.deleted = 0 AND NOT (a.invite_num <=> COALESCE(r.active_relations, 0));

SELECT COLUMN_NAME, COLUMN_TYPE, CHARACTER_MAXIMUM_LENGTH, CHARACTER_SET_NAME, COLLATION_NAME, IS_NULLABLE,
       CASE WHEN COLUMN_NAME = 'inviter_user_id' THEN COLUMN_DEFAULT ELSE NULL END AS inviter_default
FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_ai'
  AND COLUMN_NAME IN ('id', 'user_id', 'invite_code', 'inviter_user_id');

SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME, SUB_PART
FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user_ai'
ORDER BY INDEX_NAME, SEQ_IN_INDEX;

SELECT COUNT(*) AS changesets,
       COUNT(CASE WHEN ID = '20261211_expand_invite_code' AND EXECTYPE = 'EXECUTED' THEN 1 END) AS length_migration,
       COUNT(CASE WHEN ID = '20261212_unique_invite_code' AND EXECTYPE = 'EXECUTED' THEN 1 END) AS uniqueness_migration,
       COUNT(CASE WHEN ID = '20261212_invite_code_issuance' AND EXECTYPE = 'EXECUTED' THEN 1 END) AS issuance_migration
FROM DATABASECHANGELOG;

SELECT
    (SELECT COUNT(*) FROM information_schema.TRIGGERS
     WHERE TRIGGER_SCHEMA = DATABASE() AND EVENT_OBJECT_TABLE = 'user_ai') AS user_ai_triggers,
    (SELECT COUNT(*) FROM information_schema.VIEWS
     WHERE TABLE_SCHEMA = DATABASE() AND LOWER(VIEW_DEFINITION) LIKE '%invite_code%') AS visible_views_mentioning_codes,
    (SELECT COUNT(*) FROM information_schema.ROUTINES
     WHERE ROUTINE_SCHEMA = DATABASE() AND LOWER(ROUTINE_DEFINITION) LIKE '%invite_code%') AS visible_routines_mentioning_codes,
    (SELECT COUNT(*) FROM information_schema.EVENTS
     WHERE EVENT_SCHEMA = DATABASE() AND LOWER(EVENT_DEFINITION) LIKE '%invite_code%') AS visible_events_mentioning_codes,
    (SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE
     WHERE REFERENCED_TABLE_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = 'user_ai'
       AND REFERENCED_COLUMN_NAME = 'invite_code') AS visible_foreign_key_columns_referencing_codes;

ROLLBACK;
