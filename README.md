# Aodai

Backend cho cửa hàng áo dài: tài khoản, sản phẩm, giỏ hàng, đặt hàng và thanh toán. Dự án viết bằng Spring Boot, tổ chức theo tính năng và dùng Strategy pattern cho phần đăng nhập và thanh toán.

## Mục lục

- [Tính năng](#tính-năng)
- [Công nghệ](#công-nghệ)
- [Kiến trúc](#kiến-trúc)
- [Chạy bằng Docker](#chạy-bằng-docker)
- [Chạy khi phát triển](#chạy-khi-phát-triển)
- [Cấu hình](#cấu-hình)
- [API](#api)
- [Cấu trúc dự án](#cấu-trúc-dự-án)
- [Kiểm thử](#kiểm-thử)
- [Chưa hoàn thiện](#chưa-hoàn-thiện)

## Tính năng

- **Tài khoản:** đăng ký, đăng nhập hai bước bằng OTP, refresh token, đăng xuất, quên mật khẩu. Tài khoản tự khóa 30 phút sau 5 lần nhập sai mật khẩu.
- **Sản phẩm:** tìm kiếm, lọc theo giá, hãng, danh mục và tồn kho. Admin tạo danh mục và sản phẩm kèm ảnh lưu trên S3.
- **Giỏ hàng:** thêm, đổi số lượng, xóa; báo khi kho không còn đủ.
- **Đơn hàng:** đặt từ giỏ, mua ngay, đặt lại đơn cũ, hủy đơn. Kho được trừ khi đặt và hoàn lại khi hủy, kể cả khi nhiều người đặt cùng lúc.
- **Thanh toán:** COD, VNPay, MoMo và chuyển khoản bằng mã VietQR. Đơn VNPay, MoMo bỏ dở sẽ tự hủy và trả hàng về kho.

## Công nghệ

| Phần | Công nghệ |
|---|---|
| Ngôn ngữ, framework | Java 21, Spring Boot 3.5 |
| Database | PostgreSQL 17, Spring Data JPA, Flyway |
| Bảo mật | Spring Security, JWT (HS512), BCrypt |
| Dịch vụ ngoài | Gmail SMTP, Twilio, AWS S3 |
| Kiểm thử | JUnit 5, MockMvc, H2 |
| Triển khai | Docker Compose |

## Kiến trúc

![Sơ đồ kiến trúc Aodai: request đi qua Spring Security tới các tính năng rồi xuống PostgreSQL, phần đăng nhập và thanh toán dùng Strategy pattern để gọi dịch vụ ngoài](docs/architecture.svg)

Khối viền nét đứt là phần đang phát triển. Chi tiết từng thư mục nằm ở mục [Cấu trúc dự án](#cấu-trúc-dự-án).

## Chạy bằng Docker

Chỉ cần cài [Docker](https://docs.docker.com/get-docker/), không cần cài Java hay PostgreSQL.

**1. Tải mã nguồn**

```bash
git clone https://github.com/viett06/Aodai.git
cd Aodai
```

**2. Tạo file cấu hình**

```bash
cp .env.example .env
```

Mở `.env` và điền hai giá trị bắt buộc:

- `DB_PASSWORD`: mật khẩu database, tự đặt.
- `SECRET_KEY`: khóa ký JWT, tạo bằng lệnh:

```bash
openssl rand -base64 64 | tr -d '\n'
```

**3. Chạy**

```bash
docker compose up -d --build
```

API chạy tại `http://localhost:8089`. Flyway tự tạo bảng trong lần chạy đầu tiên. Kiểm tra bằng:

```bash
curl http://localhost:8089/api/v1/products/search
```

**4. Tạo tài khoản admin**

Đăng nhập cần mã OTP gửi qua Gmail hoặc SMS. Khi chưa cấu hình cả hai, đăng nhập trả lỗi 503; hãy đăng ký tài khoản rồi tắt OTP và cấp quyền admin cho nó. Chỉ làm vậy trên máy phát triển.

```bash
curl -X POST http://localhost:8089/user/v1/user \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","email":"admin@example.com","password":"mat-khau-cua-ban","confirmPassword":"mat-khau-cua-ban"}'
```

```bash
docker exec aodai-db psql -U postgres -d aodai_db -c "UPDATE users SET mfa_enabled = false, role = 'ADMIN' WHERE username = 'admin'"
```

```bash
curl -X POST http://localhost:8089/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"mat-khau-cua-ban","deviceFingerprint":"may-cua-toi"}'
```

### Quản lý container

| Việc | Lệnh |
|---|---|
| Xem log server | `docker compose logs -f server` |
| Mở database | `docker exec -it aodai-db psql -U postgres -d aodai_db` |
| Dừng, giữ dữ liệu | `docker compose down` |
| Dừng và **xóa hết dữ liệu** | `docker compose down -v` |

Mọi thứ đều có tên cố định: container `aodai-db` và `aodai-server`, image `aodai-server:1.0.0`, volume `aodai-db-data`, network `aodai-network`.

## Chạy khi phát triển

Cần Java 21. Database chạy trong Docker, server chạy trên máy để sửa code và debug:

```bash
docker compose up -d db
```

```bash
./mvnw spring-boot:run
```

Chạy bằng IntelliJ cũng được: mở class `AodaiApplication` rồi bấm Run. Cả hai cách đều tự đọc file `.env` ở thư mục gốc dự án. Riêng `DB_PASSWORD` trong `.env` phải giống `spring.datasource.password` trong `application.properties`. Nếu `aodai-server` đang chạy thì dừng trước vì trùng cổng 8089:

```bash
docker compose stop server
```

Muốn đổi cấu trúc bảng, thêm file mới vào `src/main/resources/db/migration` (ví dụ `V8__them_cot.sql`). Không sửa file đã chạy, vì Flyway sẽ báo lỗi khi khởi động.

## Cấu hình

Các biến đặt trong `.env`. Thiếu biến không bắt buộc thì app vẫn chạy, chỉ tính năng tương ứng không dùng được.

| Biến | Bắt buộc | Dùng cho |
|---|---|---|
| `DB_PASSWORD` | Có | Mật khẩu PostgreSQL |
| `SECRET_KEY` | Có | Ký JWT. Đổi khóa thì mọi người phải đăng nhập lại |
| `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD` | | Gửi OTP qua Gmail, dùng [App Password](https://support.google.com/accounts/answer/185833) |
| `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM_NUMBER` | | Gửi OTP qua SMS |
| `AWS_ACCESS_KEY`, `AWS_SECRET_KEY`, `AWS_REGION`, `AWS_BUCKET_NAME` | | Lưu ảnh sản phẩm |
| `SHIPPING_STANDARD_FEE`, `SHIPPING_EXPRESS_FEE` | | Phí giao tiêu chuẩn và giao nhanh. Mặc định 30000 và 50000 |
| `SHIPPING_FREE_FROM` | | Tiền hàng từ mức này được miễn phí giao tiêu chuẩn. Mặc định 500000, đặt 0 để tắt |
| `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET` | | Thanh toán VNPay |
| `MOMO_PARTNER_CODE`, `MOMO_ACCESS_KEY`, `MOMO_SECRET_KEY` | | Thanh toán MoMo |
| `VIETQR_BANK_ID`, `VIETQR_ACCOUNT_NO`, `VIETQR_ACCOUNT_NAME` | | Tài khoản nhận chuyển khoản |
| `PUBLIC_URL` | | Địa chỉ HTTPS công khai của backend, để VNPay và MoMo báo kết quả về. Mặc định `http://localhost:8089` |
| `FRONTEND_URL` | | Trang web khách quay về sau khi thanh toán. Mặc định `http://localhost:5173` |

Database chỉ nhận kết nối từ máy đang chạy Docker. Bucket S3 cần cho phép đọc công khai (`s3:GetObject`) thư mục `products/*`.

## API

Trừ các API ghi "Công khai", mọi request cần header:

```
Authorization: Bearer <accessToken>
```

Access token có hạn 15 phút, refresh token có hạn 7 ngày.

### Tài khoản

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| POST | `/user/v1/user` | Công khai | Đăng ký |
| GET | `/user/v1/user/{userId}` | Chủ tài khoản, Admin | Xem thông tin người dùng |
| PUT | `/user/v1/user/{userId}` | Chủ tài khoản | Đổi `fullName`, `phoneNumber`, `address`. Trường không gửi thì bị xóa |
| POST | `/api/v1/auth/login` | Công khai | Bước 1: kiểm tra mật khẩu, trả về `sessionToken` |
| POST | `/api/v1/auth/mfa/select` | Công khai | Bước 2: chọn `EMAIL` hoặc `SMS` để nhận OTP |
| POST | `/api/v1/auth/mfa/verify` | Công khai | Bước 3: gửi OTP, nhận access token và refresh token |
| POST | `/api/v1/auth/refresh` | Công khai | Lấy access token mới bằng `refreshToken` |
| POST | `/api/v1/auth/logout` | Công khai | Hủy `refreshToken` và access token trong header |
| POST | `/api/v1/auth/forgot-password/initiate` | Công khai | Quên mật khẩu, bước 1: gửi `email` |
| POST | `/api/v1/auth/forgot-password/select-mfa` | Công khai | Bước 2: chọn cách nhận OTP |
| POST | `/api/v1/auth/forgot-password/complete` | Công khai | Bước 3: gửi `otpCode` và `newPassword` |

### Sản phẩm

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| GET | `/api/v1/products/search` | Công khai | Tìm kiếm, tham số ở bảng dưới |
| GET | `/api/v1/products/{id}` | Công khai | Chi tiết sản phẩm, kèm danh mục và tồn kho |
| GET | `/api/v1/products/brands` | Công khai | Các hãng đang có sản phẩm |
| GET | `/api/v1/categories` | Công khai | Tất cả danh mục |
| POST | `/api/v1/products` | Admin | Tạo sản phẩm, gửi dạng `multipart/form-data` |
| PUT | `/api/v1/products/{id}` | Admin | Sửa sản phẩm, gửi như khi tạo. Bỏ `image` hoặc `quantity` thì giữ ảnh và tồn kho cũ |
| DELETE | `/api/v1/products/{id}` | Admin | Ẩn sản phẩm khỏi cửa hàng. Đơn cũ vẫn giữ sản phẩm này |
| POST | `/api/v1/categories` | Admin | Tạo danh mục |

Tham số tìm kiếm, đều không bắt buộc:

| Tham số | Ý nghĩa |
|---|---|
| `keyword`, `brand`, `categoryId` | Từ khóa, hãng, danh mục |
| `minPrice`, `maxPrice` | Khoảng giá |
| `inStock` | `true` để chỉ lấy hàng còn trong kho |
| `sortBy`, `sortDir` | Sắp xếp theo `name`, `brand`, `price` hoặc `created_at`; `ASC` hoặc `DESC` |
| `page`, `size` | Trang bắt đầu từ 0, mặc định 20 sản phẩm mỗi trang |

Gõ `keyword` không dấu thì tìm không phân biệt dấu ("ao dai" ra "áo dài"). Có gõ dấu thì phải đúng dấu.

Ảnh sản phẩm là JPEG, PNG hoặc WebP, tối đa 5MB.

### Giỏ hàng

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| GET | `/api/v1/cart` | Đăng nhập | Xem giỏ |
| POST | `/api/v1/cart/items` | Đăng nhập | Thêm `productId`, `quantity` |
| PATCH | `/api/v1/cart/items/{productId}` | Đăng nhập | Đổi `quantity`, tối đa 20 |
| DELETE | `/api/v1/cart/items/{productId}` | Đăng nhập | Xóa một sản phẩm |
| DELETE | `/api/v1/cart` | Đăng nhập | Xóa hết giỏ |

### Đơn hàng

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| GET | `/api/v1/orders?page=0&size=20` | Đăng nhập | Đơn của mình, mới nhất trước |
| GET | `/api/v1/orders/{id}` | Đăng nhập | Một đơn của mình, kèm sản phẩm và lịch sử trạng thái |
| POST | `/api/v1/orders/from-cart` | Đăng nhập | Đặt toàn bộ giỏ hàng |
| POST | `/api/v1/orders/direct` | Đăng nhập | Mua ngay một sản phẩm |
| POST | `/api/v1/orders/{id}/reorder?paymentMethod=COD` | Đăng nhập | Đặt lại đơn cũ |
| PATCH | `/api/v1/orders/{id}/cancel` | Đăng nhập | Hủy đơn của mình |
| PATCH | `/api/v1/orders/{id}/confirm` | Admin | Đổi `orderStatus` và `paymentStatus` |
| GET | `/api/v1/admin/orders?status=PENDING&keyword=lan&page=0&size=20` | Admin | Đơn của mọi khách, mới nhất trước. `keyword` tìm theo mã đơn, username, email |
| GET | `/api/v1/admin/orders/{id}` | Admin | Một đơn bất kỳ, kèm thông tin khách, sản phẩm và lịch sử |

Đặt hàng (`from-cart`, `direct`) cần `recipientName`, `recipientPhone`, `shippingAddress` và `paymentMethod`. Không bắt buộc: `shippingMethod` (mặc định `STANDARD`), `billingAddress`, `notes`.

Trạng thái đơn hàng: `PENDING` → `PROCESSING_FINISH` → `SHIPPED` → `DELIVERED`. Đơn hủy được cho tới khi giao xong. Khách xem được ghi chú (`note`) mà admin nhập khi đổi trạng thái.

### Vận chuyển

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| GET | `/api/v1/shipping/options?subtotal=350000` | Công khai | Các cách giao, phí và số ngày giao của đơn có tiền hàng này |
| PUT | `/api/v1/admin/orders/{id}/shipment` | Admin | Nhập `carrier`, `trackingNumber`, `estimatedDelivery`. Trường không gửi thì bị xóa |

Có hai cách giao: `STANDARD` và `EXPRESS`. Phí tính theo tiền hàng, chưa phân biệt tỉnh thành hay cân nặng. Số ngày giao sửa ở `shipping.*` trong `application.properties`.

Khi đặt hàng, phí giao được cộng vào `totalAmount` và số tiền thanh toán. Đơn trả về có `subtotal` (tiền hàng) và `shipmentResponse` (cách giao, phí, người nhận, mã vận đơn, ngày giao).

Trạng thái giao hàng tự đi theo trạng thái đơn, không sửa riêng: `PENDING` → `PROCESSING` → `IN_TRANSIT` → `DELIVERED`, hoặc `CANCELLED`. Đơn đã giao hoặc đã hủy thì không đổi mã vận đơn được nữa.

### Thanh toán

| Method | Đường dẫn | Quyền | Mô tả |
|---|---|---|---|
| POST | `/api/payment/initiate` | Đăng nhập | Lấy link thanh toán mới cho `orderId` của mình |
| POST | `/api/payment/{paymentId}/confirm-manual` | Admin | Xác nhận đã nhận tiền COD hoặc chuyển khoản |
| GET | `/api/payment/webhook/vnpay` | VNPay gọi | Nhận kết quả thanh toán |
| POST | `/api/payment/webhook/momo` | MoMo gọi | Nhận kết quả thanh toán |
| GET | `/api/payment/return/vnpay`, `/api/payment/return/momo` | Công khai | Nơi khách quay về, chuyển tiếp sang frontend |

Khi đặt hàng, chọn `paymentMethod` là `COD`, `VNPAY`, `MOMO` hoặc `BANK_TRANSFER`. Kết quả trả về có `paymentResponse.url`:

- **VNPay, MoMo:** link để chuyển khách sang trang thanh toán. Trả tiền xong, đơn tự chuyển sang `PROCESSING_FINISH`; thanh toán thất bại thì đơn bị hủy. Nếu `url` là `null` vì cổng đang lỗi, gọi `/api/payment/initiate` để lấy link mới.
- **Chuyển khoản:** link ảnh mã QR có sẵn số tiền và mã đơn hàng. Admin xem sao kê rồi gọi `confirm-manual`.

Khách có 15 phút kể từ lúc đặt hàng để trả qua VNPay hoặc MoMo. Quá hạn thêm 10 phút mà chưa có tiền thì đơn tự hủy. Link MoMo có thể vẫn mở được sau khi đơn đã hủy, vì API của MoMo không cho đặt hạn.

Để nhận được kết quả thanh toán:

1. Đặt `PUBLIC_URL` là một địa chỉ HTTPS công khai, vì VNPay và MoMo không gọi được vào `localhost`.
2. Đăng ký với VNPay địa chỉ IPN là `{PUBLIC_URL}/api/payment/webhook/vnpay`. MoMo không cần bước này.

Sau khi thanh toán, khách được đưa về `{FRONTEND_URL}/orders/{orderId}?payment_status=completed` (hoặc `failed`, `pending`). Đặt hàng kèm tham số `returnUrl` nếu muốn đưa khách về trang khác.

App không tự hoàn tiền. Khi khách trả tiền cho đơn đã hủy hoặc trả hai lần, bảng `order_history` có dòng `refund needed` kèm mã giao dịch để admin hoàn tiền.

### Mã lỗi

| Mã | Ý nghĩa |
|---|---|
| 400 | Dữ liệu gửi lên không hợp lệ |
| 401 | Sai mật khẩu, hoặc token thiếu, hết hạn hay đã đăng xuất |
| 403 | Không đủ quyền |
| 404 | Không có sản phẩm hoặc đơn hàng này, hoặc đơn là của người khác |
| 409 | Trùng dữ liệu, hết hàng, hoặc trạng thái đơn không cho phép |
| 413 | Ảnh quá lớn |
| 429 | Yêu cầu đặt lại mật khẩu quá nhiều lần |
| 503 | Gmail và Twilio, S3 hoặc cổng thanh toán chưa cấu hình; S3 hoặc cổng thanh toán đang lỗi |

## Cấu trúc dự án

```
src/main/java/com/viet/aodai
├── auth        đăng nhập, OTP, JWT, quên mật khẩu
├── user        tài khoản
├── product     sản phẩm, danh mục, tồn kho
├── cart        giỏ hàng
├── order       đơn hàng
├── payment     thanh toán
├── shipment    vận chuyển
└── core        xử lý lỗi, cấu hình chung, upload ảnh
```

Mỗi tính năng chia thành `controller`, `service`, `repository` và `domain` (entity, request, response, mapper).

### Strategy pattern

**Đăng nhập:** `AuthServiceImpl` chọn `AuthStrategy` theo bước hiện tại.

| Bước (`AuthStep`) | Lớp xử lý |
|---|---|
| `PASSWORD_VERIFY` | `PasswordAuthStrategy` |
| `MFA_REQUIRED` | `MfaSelectionStrategy` |
| `MFA_VERIFY` | `MfaVerificationStrategy` |

**Thanh toán:** `PaymentServiceImpl` chọn `PaymentGatewayHandler` theo phương thức khách chọn.

| Phương thức (`PaymentMethod`) | Lớp xử lý |
|---|---|
| `COD` | `CodHandler` |
| `BANK_TRANSFER` | `BankTransferHandler` |
| `VNPAY` | `VnPayHandler` |
| `MOMO` | `MomoHandler` |

Muốn thêm cổng thanh toán, thêm giá trị vào `PaymentMethod` (nếu chưa có) và viết một lớp `@Component` cài đặt `PaymentGatewayHandler`. Không phải sửa `PaymentServiceImpl`.

## Kiểm thử

```bash
./mvnw test -Dtest='!AodaiApplicationTests'
```

Các test này gọi API qua HTTP với database H2 trong bộ nhớ, không cần PostgreSQL, Gmail hay S3. Riêng `AodaiApplicationTests` kiểm tra app khởi động được với PostgreSQL thật, nên cần bật database trước:

```bash
docker compose up -d db
```

```bash
./mvnw test
```

## Chưa hoàn thiện

- VNPay và MoMo đã được kiểm thử bằng cổng giả lập theo tài liệu, chưa thử với tài khoản sandbox.
- Chưa có API để admin sửa và xóa danh mục.
- Chưa nối với hãng vận chuyển: admin tự nhập mã vận đơn, phí giao chưa tính theo tỉnh thành.
- Đánh giá sản phẩm mới có bảng dữ liệu, chưa có API.
- Phiên chờ nhập OTP lưu trong bộ nhớ, nên khởi động lại server là mất và chưa chạy được nhiều server cùng lúc.
