# SkyBooking — Airline Ticket Booking System

SkyBooking là ứng dụng web đặt vé máy bay được xây dựng bằng **Java 21 và Spring Boot**. Hệ thống hỗ trợ tìm kiếm chuyến bay, xem sơ đồ ghế, giữ ghế tạm thời, đặt vé một chiều/khứ hồi, thanh toán qua VNPAY Sandbox, quản lý voucher và các chức năng quản trị.

> **Phạm vi tài liệu:** README này mô tả mã nguồn trên nhánh `main` tại commit `d646f51447604170e07b2fa069cbfc049d7d3ba6` (`Fix booking logic and seat state`). Khi kiến trúc hoặc cấu hình thay đổi, cần cập nhật lại tài liệu tương ứng.

## 1. Công nghệ sử dụng

| Thành phần | Công nghệ |
|---|---|
| Ngôn ngữ và runtime | Java 21 |
| Backend | Spring Boot 4.0.8, Spring WebMVC |
| Bảo mật | Spring Security, JWT, BCrypt |
| Persistence | Spring Data JPA, Hibernate |
| Cơ sở dữ liệu | MySQL |
| Distributed lock | Redis 7, Spring Data Redis |
| Thanh toán | VNPAY Sandbox, API 2.1.0, HMAC-SHA512 |
| API documentation | SpringDoc OpenAPI / Swagger UI |
| Frontend | HTML, CSS, JavaScript (static resources trong Spring Boot) |
| Build | Maven Wrapper |

## 2. Kiến trúc tổng thể

SkyBooking hiện được tổ chức theo **Layered Architecture** và triển khai dưới dạng **Spring Boot Monolithic Application**. Frontend tĩnh và backend REST API cùng được phục vụ bởi một ứng dụng Spring Boot; MySQL, Redis và VNPAY là các hệ thống phụ thuộc bên ngoài.

![SKYBOOKING Architecture Diagram](flightbooking/assets/SkyBooking_Architecture_Overview.png)

### 2.1. Các phần tử kiến trúc

| Vùng | Thành phần chính | Trách nhiệm |
|---|---|---|
| Client / Presentation | Browser, `static/index.html`, `static/css`, `static/js` | Hiển thị giao diện và gửi HTTP request tới backend |
| Security & Cross-cutting | `SecurityConfig`, `JwtAuthFilter`, `JwtService`, `GlobalExceptionHandler` | Xác thực JWT, phân quyền và chuẩn hóa xử lý lỗi |
| API / Controller | `AuthController`, `FlightController`, `BookingController`, `PaymentController`, `AdminController`, ... | Tiếp nhận request, gọi nghiệp vụ và trả response/DTO |
| Business Logic | Các lớp trong `service/` | Xử lý nghiệp vụ tìm chuyến bay, định giá, giữ ghế, đặt vé, thanh toán, voucher và quản trị |
| Background Processing | `SeatReleaseScheduler`, `SeatExpirationService` | Tìm và xử lý ghế hết hạn giữ chỗ theo lịch |
| Persistence | Các lớp trong `repository/` và `entity/` | Truy xuất và ánh xạ dữ liệu quan hệ thông qua Spring Data JPA/Hibernate |
| External Infrastructure | MySQL, Redis, VNPAY | Lưu trữ dữ liệu, khóa ghế phân tán và xử lý thanh toán bên ngoài |

### 2.2. Các service tiêu biểu

- **Identity:** `AuthService` — đăng ký, đăng nhập và phát hành JWT.
- **Flight & Pricing:** `FlightService`, `PricingService`, `SeatService` — tìm kiếm chuyến bay, tính giá động và hiển thị sơ đồ ghế.
- **Booking & Seat Lifecycle:** `BookingService`, `RedisLockService`, `SeatExpirationService`, `SeatReleaseScheduler` — giữ ghế, tạo/hủy booking và xử lý thời hạn giữ ghế.
- **Payment:** `PaymentService`, `VnPayService` — tạo giao dịch, tạo URL thanh toán, xác minh chữ ký và xử lý IPN.
- **Administration & Commercial:** `AdminService`, `VoucherService`, `DataSeeder` — chức năng quản trị, voucher và dữ liệu mẫu.

> **Lưu ý về ranh giới layer:** Phần lớn luồng API đi từ Controller qua Service tới Repository. Tuy nhiên, trong mã nguồn hiện tại có một số controller (ví dụ `SavedPassengerController`, `AncillaryController`) truy cập Repository trực tiếp. Sơ đồ có ký hiệu đường nét đứt để phản ánh ngoại lệ này, thay vì mô tả rằng mọi request đều đi qua Service.

## 3. Cấu trúc mã nguồn

Các mã nguồn backend chính nằm trong `flightbooking/src/main/java/com/example/flightbooking/`.

```text
flightbooking/
├── src/main/java/com/example/flightbooking/
│   ├── config/         # Spring Security và cấu hình ứng dụng
│   ├── controller/     # REST API endpoints
│   ├── dto/            # Request / Response objects
│   ├── entity/         # JPA entities và enum nghiệp vụ
│   ├── exception/      # API exception và global exception handler
│   ├── repository/     # Spring Data JPA repositories
│   ├── security/       # JWT filter và JWT service
│   └── service/        # Business services và background services
│
├── src/main/resources/
│   ├── application.yaml
│   └── static/
│       ├── index.html
│       ├── payment-result.html
│       ├── css/style.css
│       └── js/app.js
│
├── docker-compose.yml # Redis container
├── pom.xml
├── mvnw
└── mvnw.cmd
```

## 4. Yêu cầu môi trường

Cài đặt các thành phần sau trước khi chạy dự án:

- JDK 21.
- MySQL Server và một tài khoản có quyền tạo/sử dụng database `flight_booking`.
- Docker Desktop hoặc Docker Engine để chạy Redis.
- Git (nếu clone repository).

**Lưu ý:** `flightbooking/docker-compose.yml` hiện chỉ định nghĩa Redis; MySQL cần được cài đặt/chạy riêng. JDBC URL trong `application.yaml` có `createDatabaseIfNotExist=true`, vì vậy MySQL có thể tự tạo database nếu tài khoản kết nối có đủ quyền.

## 5. Cài đặt và chạy ứng dụng

### 5.1. Clone repository

```bash
git clone https://github.com/NgoQuocChinh1112/Airline-Ticket-Booking-System.git
cd Airline-Ticket-Booking-System/flightbooking
```

### 5.2. Khởi chạy Redis

Chạy tại thư mục `flightbooking/`:

```bash
docker compose up -d redis
```

Kiểm tra container:

```bash
docker compose ps
```

Redis mặc định lắng nghe tại `localhost:6379`.

### 5.3. Cấu hình MySQL và ứng dụng

Các giá trị mặc định trong `src/main/resources/application.yaml`:

| Biến môi trường | Giá trị mặc định | Ý nghĩa |
|---|---|---|
| `PORT` | `3000` | Cổng HTTP của ứng dụng |
| `DB_HOST` | `localhost` | Máy chủ MySQL |
| `DB_PORT` | `3306` | Cổng MySQL |
| `DB_NAME` | `flight_booking` | Tên database |
| `DB_USER` | `root` | Tài khoản MySQL |
| `DB_PASSWORD` | `123456` | Mật khẩu MySQL mặc định trong cấu hình mẫu |
| `REDIS_HOST` | `localhost` | Máy chủ Redis |
| `REDIS_PORT` | `6379` | Cổng Redis |
| `JWT_SECRET` | Giá trị mẫu trong YAML | Khóa ký JWT |
| `JWT_EXPIRATION_MS` | `86400000` | Thời hạn JWT, tính bằng mili giây |
| `SEAT_HOLD_SECONDS` | `900` | Thời gian giữ ghế mặc định, tính bằng giây |

Không nên sử dụng mật khẩu database hoặc JWT secret mặc định ở môi trường chia sẻ/production. Hãy đặt các biến môi trường riêng cho máy của mình.

Ví dụ PowerShell (chỉ có hiệu lực trong cửa sổ terminal hiện tại):

```powershell
$env:DB_HOST = "localhost"
$env:DB_PORT = "3306"
$env:DB_NAME = "flight_booking"
$env:DB_USER = "root"
$env:DB_PASSWORD = "<MYSQL_PASSWORD>"
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6379"
$env:JWT_SECRET = "<LONG_RANDOM_SECRET>"
```

### 5.4. Build và chạy backend

Trên Windows PowerShell:

```powershell
.\mvnw.cmd clean test
.\mvnw.cmd spring-boot:run
```

Trên macOS/Linux:

```bash
./mvnw clean test
./mvnw spring-boot:run
```

Khi ứng dụng khởi động thành công:

- Website: <http://localhost:3000/>
- Swagger UI: <http://localhost:3000/swagger-ui/index.html>
- OpenAPI JSON: <http://localhost:3000/v3/api-docs>

`DataSeeder` sẽ tạo dữ liệu mẫu cho user, ancillary, voucher, sân bay, máy bay, chuyến bay, ghế và pricing rule khi các điều kiện seed tương ứng thỏa mãn. Một số dữ liệu chỉ được seed khi bảng đang rỗng; không nên coi việc khởi động lại ứng dụng là thao tác reset database.

## 6. Cấu hình thanh toán VNPAY Sandbox

SkyBooking tích hợp cổng thanh toán VNPAY Sandbox theo API 2.1.0. `VnPayService` tạo URL thanh toán, ký dữ liệu bằng HMAC-SHA512 và kiểm tra chữ ký phản hồi. `PaymentController` cung cấp endpoint nhận IPN và endpoint truy vấn trạng thái giao dịch.

Tài liệu chính thức:

- [VNPAY — Kết nối Cổng thanh toán](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html)
- [VNPAY — Chuyển đổi phiên bản và thuật toán mã hóa](https://sandbox.vnpayment.vn/apis/docs/chuyen-doi-thuat-toan/changeTypeHash.html)
- [Đăng ký môi trường Sandbox](http://sandbox.vnpayment.vn/devreg/)

### 6.1. Đăng ký tài khoản tích hợp Sandbox

1. Mở trang [đăng ký VNPAY Sandbox](http://sandbox.vnpayment.vn/devreg/).
2. Điền thông tin website/đơn vị theo biểu mẫu đăng ký.
3. Làm theo hướng dẫn đăng ký và kiểm tra email nhận thông tin kết nối Sandbox.
4. Lưu lại hai thông tin do VNPAY cấp: **TMN Code** (`vnp_TmnCode`) và **Hash Secret** (`vnp_HashSecret`).

TMN Code và Hash Secret là thông tin riêng của merchant. Không đưa chúng vào Git, README công khai, ảnh chụp màn hình hoặc log chia sẻ.

### 6.2. Khai báo biến môi trường VNPAY

Dự án đọc các biến sau từ `application.yaml`:

| Biến môi trường | Ý nghĩa | Giá trị Sandbox |
|---|---|---|
| `VNPAY_TMN_CODE` | Mã định danh merchant do VNPAY cấp | `<TMN_CODE>` |
| `VNPAY_HASH_SECRET` | Khóa bí mật dùng tạo/kiểm tra checksum | `<HASH_SECRET>` |
| `VNPAY_PAYMENT_URL` | URL cổng thanh toán | `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html` |
| `VNPAY_RETURN_URL` | URL trình duyệt được chuyển về sau thanh toán | `http://localhost:3000/payment-result.html` khi chạy local |

Ví dụ PowerShell:

```powershell
$env:VNPAY_TMN_CODE = "<TMN_CODE>"
$env:VNPAY_HASH_SECRET = "<HASH_SECRET>"
$env:VNPAY_PAYMENT_URL = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"
$env:VNPAY_RETURN_URL = "http://localhost:3000/payment-result.html"
```

Khởi động lại ứng dụng sau khi thay đổi biến môi trường. Nếu chưa cấu hình TMN Code, Hash Secret hoặc Return URL hợp lệ, `VnPayService` sẽ từ chối tạo URL thanh toán.

### 6.3. Cấu hình IPN URL

IPN và Return URL có nhiệm vụ khác nhau:

- **Return URL** (`vnp_ReturnUrl`): VNPAY chuyển hướng trình duyệt của khách hàng về trang kết quả thanh toán. Trong dự án, trang này là `/payment-result.html`.
- **IPN URL**: Máy chủ VNPAY gọi trực tiếp tới backend merchant để thông báo kết quả giao dịch. Backend cần xác minh chữ ký và cập nhật trạng thái giao dịch. Trong dự án, endpoint là `GET /payments/vnpay/ipn`.

Khi chạy local, VNPAY không thể gọi trực tiếp vào `localhost` trên máy của lập trình viên. Để kiểm thử IPN, cần expose cổng `3000` ra Internet qua một HTTPS tunnel hoặc triển khai backend lên một host public có HTTPS.

Ví dụ dùng ngrok:

```bash
ngrok http 3000
```

Giả sử ngrok cấp URL public `https://<PUBLIC_HOST>`, thực hiện:

1. Cấu hình IPN URL trong phần cấu hình merchant Sandbox của VNPAY thành:
   `https://<PUBLIC_HOST>/payments/vnpay/ipn`
2. Đặt Return URL về cùng host nếu muốn trình duyệt kiểm thử đi qua tunnel:

   ```powershell
   $env:VNPAY_RETURN_URL = "https://<PUBLIC_HOST>/payment-result.html"
   ```

3. Khởi động lại backend sau khi đổi `VNPAY_RETURN_URL`.
4. Đảm bảo tunnel vẫn hoạt động trong suốt quá trình kiểm thử.

**IPN URL không phải biến `VNPAY_IPN_URL` trong ứng dụng:** mã nguồn hiện tại không đọc biến này. IPN URL được khai báo tại cấu hình merchant của VNPAY; endpoint backend cố định là `/payments/vnpay/ipn` và sử dụng HTTP GET.

### 6.4. Luồng thanh toán VNPAY trong dự án

1. Người dùng đăng nhập, chọn chuyến bay/ghế và tạo booking.
2. Frontend gửi request tạo thanh toán tới `POST /payments` kèm JWT.
3. Backend tạo Payment, gọi `VnPayService` để tạo URL thanh toán và trả về `checkoutUrl`.
4. Trình duyệt chuyển người dùng tới `checkoutUrl` của VNPAY Sandbox.
5. Sau khi khách hàng hoàn tất hoặc hủy thanh toán, VNPAY chuyển hướng trình duyệt về `VNPAY_RETURN_URL`.
6. Đồng thời, VNPAY gửi IPN tới `GET /payments/vnpay/ipn`. Backend xác minh checksum rồi xử lý kết quả giao dịch.
7. Trang `payment-result.html` truy vấn `GET /payments/vnpay/status/{paymentCode}` để hiển thị trạng thái Payment và Booking.

Không nên coi việc trình duyệt quay về Return URL là bằng chứng thanh toán thành công. Trạng thái hiển thị cần được đối chiếu với trạng thái giao dịch do backend ghi nhận sau khi xử lý IPN.

### 6.5. Request tạo thanh toán

Thanh toán một booking:

```http
POST /payments
Authorization: Bearer <JWT_TOKEN>
Content-Type: application/json
```

```json
{
  "bookingId": "<BOOKING_UUID>"
}
```

Thanh toán một booking group (ví dụ hồ sơ khứ hồi):

```json
{
  "bookingGroupCode": "<BOOKING_GROUP_CODE>"
}
```

Response có trường `checkoutUrl`; frontend sử dụng URL này để điều hướng người dùng sang VNPAY.

### 6.6. Kiểm thử Sandbox

- Tạo booking còn hiệu lực và đảm bảo ghế vẫn trong thời gian giữ chỗ.
- Tạo thanh toán để nhận `checkoutUrl`.
- Mở URL thanh toán và dùng phương thức/thông tin thẻ kiểm thử do tài liệu hoặc môi trường Sandbox VNPAY cung cấp tại thời điểm kiểm thử.
- Kiểm tra log backend để xác nhận IPN đã được nhận và xử lý.
- Kiểm tra `GET /payments/vnpay/status/{paymentCode}` và trạng thái trong mục booking của người dùng.

Không dùng thông tin thẻ thật cho môi trường Sandbox. Dữ liệu thẻ/tài khoản kiểm thử có thể thay đổi theo hướng dẫn của VNPAY; hãy lấy từ tài liệu Sandbox chính thức thay vì chép thông tin thẻ từ README hoặc nguồn không chính thức.

## 7. API chính

Các endpoint dưới đây dùng trực tiếp từ root URL, ví dụ `http://localhost:3000/bookings`. **Mã nguồn hiện tại không sử dụng tiền tố `/api`.**

| Nhóm | Method | Endpoint | Quyền truy cập |
|---|---|---|---|
| Authentication | `POST` | `/auth/register` | Public |
| Authentication | `POST` | `/auth/login` | Public |
| Flight | `GET` | `/flights/airports` | Public |
| Flight | `GET` | `/flights/search` | Public |
| Flight | `GET` | `/flights/calendar-prices` | Public |
| Flight | `GET` | `/flights/{id}` | Public |
| Seat | `GET` | `/flights/{flightId}/seats` | Public theo SecurityConfig hiện tại |
| Booking | `POST` | `/bookings/hold-seat` | JWT |
| Booking | `POST` | `/bookings` | JWT |
| Booking | `POST` | `/bookings/round-trip` | JWT |
| Booking | `GET` | `/bookings/my-bookings` | JWT |
| Booking | `GET` | `/bookings/lookup` | Public (PNR + email) |
| Booking | `POST` | `/bookings/{id}/cancel` | JWT |
| Booking | `POST` | `/bookings/{id}/check-in` | JWT |
| Payment | `POST` | `/payments` | JWT |
| Payment | `POST` | `/payments/{paymentCode}/sandbox/complete` | JWT |
| Payment | `GET` | `/payments/vnpay/ipn` | Public callback từ VNPAY |
| Payment | `GET` | `/payments/vnpay/status/{paymentCode}` | Public theo SecurityConfig hiện tại |
| Ancillary | `GET` | `/ancillaries` | Public |
| Voucher | `GET` | `/vouchers/validate` | Public |
| Saved Passenger | `GET`, `POST` | `/passengers/saved` | JWT |
| Saved Passenger | `DELETE` | `/passengers/saved/{id}` | JWT |
| Admin | `*` | `/admin/**` | Role ADMIN |

Swagger UI liệt kê chi tiết request/response schema tại <http://localhost:3000/swagger-ui/index.html> khi ứng dụng đang chạy.

## 8. Bảo mật và cấu hình khi triển khai

- Không commit `VNPAY_HASH_SECRET`, `JWT_SECRET`, mật khẩu database hoặc thông tin xác thực khác.
- Dùng secret riêng cho từng môi trường; không tái sử dụng credential Sandbox ở Production.
- Chỉ dùng HTTPS và domain public ổn định cho môi trường triển khai thực tế.
- Kiểm tra lại danh sách endpoint `permitAll` trong `SecurityConfig` trước khi đưa hệ thống ra Internet.
- Cấu hình CORS theo domain frontend được phép thay vì để wildcard trong môi trường production.
- `spring.jpa.hibernate.ddl-auto=update` phù hợp cho môi trường phát triển; cân nhắc migration có kiểm soát trước khi triển khai production.
- Tài khoản và dữ liệu do `DataSeeder` tạo chỉ phục vụ demo/local; cần thay đổi hoặc loại bỏ thông tin mặc định trước khi triển khai công khai.

## 9. Tài liệu tham khảo

- [Repository — Airline Ticket Booking System](https://github.com/NgoQuocChinh1112/Airline-Ticket-Booking-System)
- [VNPAY — Payment Gateway Integration](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html)
- [VNPAY — Checksum Algorithm Migration](https://sandbox.vnpayment.vn/apis/docs/chuyen-doi-thuat-toan/changeTypeHash.html)
- [VNPAY — Sandbox Registration](http://sandbox.vnpayment.vn/devreg/)
