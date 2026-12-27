-- NUMERIC(10,2) chỉ chứa được dưới 100 triệu: 20 bộ giá 5 triệu đã làm đặt hàng bị lỗi
ALTER TABLE orders ALTER COLUMN total_amount SET DATA TYPE NUMERIC(15,2);
ALTER TABLE order_items ALTER COLUMN total_price SET DATA TYPE NUMERIC(15,2);
ALTER TABLE payments ALTER COLUMN amount SET DATA TYPE NUMERIC(15,2);
