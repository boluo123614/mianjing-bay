-- Modified for InterviewPrepBay public baseline: private seed data omitted.

-- Published baseline omits upstream demo or operator data.


SET @user_id = LAST_INSERT_ID();
-- Published baseline omits upstream demo or operator data.



-- 评论长度调整，最大支持1024
ALTER TABLE comment MODIFY COLUMN content varchar(1024) DEFAULT '' NOT NULL COMMENT '评论内容';
