-- 剩餘名額：下單時用一句條件更新扣減（remaining_quota > 0 才扣），不先讀出再寫回。
-- 先允許 NULL、補值、再改成 NOT NULL：既有資料的剩餘名額等於總名額（還沒有任何訂單）。
ALTER TABLE activity ADD remaining_quota INT NULL;

UPDATE activity SET remaining_quota = total_quota;

ALTER TABLE activity ALTER COLUMN remaining_quota INT NOT NULL;

-- 最後一道防線：就算程式有 bug，資料庫也不允許超賣（負數）或剩餘多於總數
ALTER TABLE activity ADD CONSTRAINT ck_activity_remaining_quota
    CHECK (remaining_quota >= 0 AND remaining_quota <= total_quota);

-- 訂單。表名用複數 orders：ORDER 是 SQL 保留字。
CREATE TABLE orders (
    id          BIGINT IDENTITY(1, 1) NOT NULL,
    -- 對外 id，理由同 activity.public_id（V2）
    public_id   UNIQUEIDENTIFIER      NOT NULL,
    activity_id BIGINT                NOT NULL,
    -- 下單的使用者。目前由 X-User-Id 標頭提供（暫時做法），之後由身分驗證取代
    user_id     UNIQUEIDENTIFIER      NOT NULL,
    status      VARCHAR(20)           NOT NULL,
    -- 程式一律寫入 UTC
    created_at  DATETIMEOFFSET(6)     NOT NULL,
    CONSTRAINT pk_orders PRIMARY KEY (id),
    CONSTRAINT fk_orders_activity FOREIGN KEY (activity_id) REFERENCES activity (id),
    -- 同一人同一活動只能有一筆：重複下單由資料庫擋下，不靠程式先查再寫
    CONSTRAINT uq_orders_activity_user UNIQUE (activity_id, user_id),
    CONSTRAINT ck_orders_status CHECK (status IN ('CREATED'))
);

CREATE UNIQUE NONCLUSTERED INDEX uq_orders_public_id ON orders (public_id);
