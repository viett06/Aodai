-- Đơn hàng cũ còn trỏ tới sản phẩm nên không xóa hẳn được, chỉ đánh dấu để ẩn khỏi cửa hàng
ALTER TABLE products ADD COLUMN deleted BOOLEAN NOT NULL DEFAULT FALSE;
