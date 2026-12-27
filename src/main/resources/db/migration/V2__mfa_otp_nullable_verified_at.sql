-- verified_at chỉ có giá trị sau khi OTP được xác thực
ALTER TABLE mfa_otp ALTER COLUMN verified_at DROP NOT NULL;
