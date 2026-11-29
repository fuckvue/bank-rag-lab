-- RTF 源库示例：结构与 rtf-lake/conf/binlog.properties、spark_rtf*.properties 对齐
-- 知识文档由应用启动时的 RtfDemoSeeder 用 JDBC 写入，避免 init SQL 的字符集问题。
CREATE DATABASE IF NOT EXISTS test DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE test;
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS test_usermessage (
    id INT PRIMARY KEY,
    name VARCHAR(64),
    age INT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS test_studentscore (
    id INT PRIMARY KEY,
    name VARCHAR(64),
    score INT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS kb_document (
    doc_id VARCHAR(64) PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    domain VARCHAR(40),
    security_level VARCHAR(20),
    effective_date VARCHAR(20),
    source VARCHAR(100),
    content LONGTEXT,
    updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

REPLACE INTO test_usermessage (id, name, age) VALUES
    (1, '张三', 28),
    (2, '李四', 34),
    (3, '王五', 25),
    (4, '赵六', 41),
    (5, '钱七', 30);

REPLACE INTO test_studentscore (id, name, score) VALUES
    (1, '张三', 92),
    (2, '李四', 85),
    (3, '王五', 78),
    (4, '赵六', 96),
    (5, '钱七', 88);

-- binlog 消费需要复制权限（rtf-lake 文档要求）
GRANT SELECT, REPLICATION SLAVE, REPLICATION CLIENT ON *.* TO 'rtfuser'@'%';
FLUSH PRIVILEGES;
