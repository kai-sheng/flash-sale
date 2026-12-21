-- 情境 A 跑完後的核對查詢。
--
-- 用 sqlcmd 執行，ACTIVITY_ID 填情境 A 印出的 activityId（指令見 docs/load-test.md）：
--   -v ACTIVITY_ID=<activityId>
--
-- 預期（名額 100）：訂單數 100、不重複使用者數 100、剩餘名額 0，最後一欄是 OK。

SET NOCOUNT ON;

DECLARE @activity_public_id UNIQUEIDENTIFIER = '$(ACTIVITY_ID)';

-- 1. 總覽：訂單數、不重複使用者數、剩餘名額，以及三者是否一致
SELECT
    a.total_quota,
    a.remaining_quota,
    COUNT(o.id)               AS order_count,
    COUNT(DISTINCT o.user_id) AS distinct_users,
    CASE
        WHEN COUNT(o.id) = a.total_quota
         AND COUNT(DISTINCT o.user_id) = a.total_quota
         AND a.remaining_quota = 0
        THEN 'OK'
        ELSE 'MISMATCH'
    END                       AS result
FROM activity a
LEFT JOIN orders o ON o.activity_id = a.id
WHERE a.public_id = @activity_public_id
GROUP BY a.total_quota, a.remaining_quota;

-- 2. 同一個使用者有多筆訂單的清單（應該沒有任何一列）
SELECT o.user_id, COUNT(*) AS order_count
FROM orders o
JOIN activity a ON a.id = o.activity_id
WHERE a.public_id = @activity_public_id
GROUP BY o.user_id
HAVING COUNT(*) > 1;

-- 3. 名額帳是否平衡：已售出（總名額 - 剩餘名額）應等於訂單數（應該沒有任何一列）
SELECT a.total_quota - a.remaining_quota AS sold, COUNT(o.id) AS order_count
FROM activity a
LEFT JOIN orders o ON o.activity_id = a.id
WHERE a.public_id = @activity_public_id
GROUP BY a.total_quota, a.remaining_quota
HAVING a.total_quota - a.remaining_quota <> COUNT(o.id);
GO
