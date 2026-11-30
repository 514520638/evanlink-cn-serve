-- 上线前备份数据库；先发布停止记录密码的代码，再执行本脚本。
-- 只清理旧验证日志中的密码，保留其他记录。不修改管理员凭据。
START TRANSACTION;
UPDATE resume_record SET password = NULL WHERE password IS NOT NULL;
COMMIT;
-- 结果应为 0，不输出任何历史密码。
SELECT COUNT(*) AS remaining_password_rows FROM resume_record WHERE password IS NOT NULL;
