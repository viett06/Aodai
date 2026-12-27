-- Payment.qrUrl được Hibernate ánh xạ thành qr_url, còn V1 tạo cột tên qrUrl
ALTER TABLE payments RENAME COLUMN qrUrl TO qr_url;
