-- 對外 id：API 的網址與回應一律用它，內部流水號 id 只用在資料表之間的關聯，不對外公開。
-- 流水號容易被猜：看到 131 就知道可以從 1 試到 131，也能推算出資料總量。
--
-- 叢集主鍵仍是 id（寫入永遠在最後一頁）；public_id 是隨機值，只放在非叢集的唯一索引，碎片只影響這個索引。
-- DEFAULT NEWID() 用來幫既有資料補值；平常由程式產生後寫入。
ALTER TABLE activity ADD public_id UNIQUEIDENTIFIER NOT NULL
    CONSTRAINT df_activity_public_id DEFAULT NEWID();

CREATE UNIQUE NONCLUSTERED INDEX uq_activity_public_id ON activity (public_id);
