-- 玩家变量按玩家、本服或共享分区、变量 ID 保存。启动 UUID 只用于会话变量。
-- name 包含两字符前缀（s/、l/、g/）及最多 64 字符的变量 ID。
CREATE TABLE IF NOT EXISTS `{prefix}_variables`
(
    `player_uuid` BINARY(16) NOT NULL,
    `backend` BINARY(16) NOT NULL,
    `name` VARCHAR(66) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    `number` DOUBLE NOT NULL,
    `expires` BIGINT NOT NULL,
    `boot` BINARY(16) NOT NULL,
    `type` VARCHAR(8) NULL,
    `text` TEXT NULL,
    `flag` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`player_uuid`, `backend`, `name`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
