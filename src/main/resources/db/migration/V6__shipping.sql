-- Người nhận có thể khác chủ tài khoản
ALTER TABLE shipments ADD COLUMN recipient_name VARCHAR(100);
ALTER TABLE shipments ADD COLUMN recipient_phone VARCHAR(20);
-- Hãng vận chuyển, admin nhập cùng mã vận đơn khi gửi hàng
ALTER TABLE shipments ADD COLUMN carrier VARCHAR(100);

-- Từ nay đơn nào cũng có thông tin giao hàng. Đơn cũ không tính phí,
-- tên và số điện thoại người nhận đã nằm sẵn trong shipping_address
INSERT INTO shipments (order_id, shipping_method, status, shipping_address, shipping_cost, created_at, updated_at)
SELECT o.id,
       'STANDARD',
       CASE o.status
           WHEN 'PENDING' THEN 'PENDING'
           WHEN 'PROCESSING_FINISH' THEN 'PROCESSING'
           WHEN 'SHIPPED' THEN 'IN_TRANSIT'
           WHEN 'DELIVERED' THEN 'DELIVERED'
           ELSE 'CANCELLED'
       END,
       o.shipping_address,
       0,
       o.created_at,
       o.updated_at
FROM orders o
WHERE NOT EXISTS (SELECT 1 FROM shipments s WHERE s.order_id = o.id);
