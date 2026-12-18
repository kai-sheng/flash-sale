-- 活動資料表。檔名的 V1 是版本號，Flyway 依版本號順序執行，每個檔案只執行一次；
-- 已執行過的檔案不可再修改，要改表就新增 V2、V3。
CREATE TABLE activity (
    id              BIGINT IDENTITY(1, 1) NOT NULL,
    code            VARCHAR(32)           NOT NULL,
    -- 名稱要存中文，所以用 NVARCHAR；VARCHAR 存中文會變成問號
    name            NVARCHAR(100)         NOT NULL,
    organizer_email VARCHAR(254)          NOT NULL,
    -- 帶時區位移的時間，程式一律寫入 UTC
    starts_at       DATETIMEOFFSET(6)     NOT NULL,
    ends_at         DATETIMEOFFSET(6)     NOT NULL,
    total_quota     INT                   NOT NULL,
    -- 樂觀鎖的版本號：每次 UPDATE 加 1，UPDATE 時以 WHERE version = ? 比對
    version         BIGINT                NOT NULL,
    CONSTRAINT pk_activity PRIMARY KEY (id),
    CONSTRAINT uq_activity_code UNIQUE (code),
    CONSTRAINT ck_activity_total_quota CHECK (total_quota > 0),
    CONSTRAINT ck_activity_period CHECK (ends_at > starts_at)
);
