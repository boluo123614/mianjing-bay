-- Modified for InterviewPrepBay public baseline: private seed data omitted.
alter table user_info add `ip` json not null comment '用户的ip信息' after `extend`;
-- Published baseline omits upstream demo or operator data.
