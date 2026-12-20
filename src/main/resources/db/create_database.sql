-- 首次部署时由有权限的数据库管理员执行（业务账号通常没有 CREATE DATABASE 权限）
-- 数据库名/账号名与 application.yml 默认值一致，可通过 MYSQL_DATABASE / MYSQL_USERNAME 覆盖
CREATE DATABASE IF NOT EXISTS pi_studio
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

-- 创建业务账号并授权（把 <YOUR_STRONG_PASSWORD> 替换为你的强密码；不要把真实密码提交到仓库）
-- CREATE USER IF NOT EXISTS 'pi_studio'@'%' IDENTIFIED BY '<YOUR_STRONG_PASSWORD>';
-- GRANT ALL PRIVILEGES ON pi_studio.* TO 'pi_studio'@'%';
-- FLUSH PRIVILEGES;