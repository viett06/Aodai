-- Mã gửi cho VNPay/MoMo ở lần tạo link thanh toán gần nhất
ALTER TABLE payments ADD COLUMN gateway_ref VARCHAR(50);
