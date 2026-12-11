# Auction-System-LTNC — Hệ thống Đấu giá Trực tuyến (Client–Server)

Bài tập lớn môn **Lập trình Nâng cao (LTNC 2026)** — Ứng dụng đấu giá trực tuyến đa người dùng xây dựng bằng **Java 17**, **JavaFX 21**, **TCP Socket** và **Maven đa module**.

---

## 1. Giới thiệu hệ thống & Kiến trúc

Hệ thống cho phép nhiều người dùng (`Admin`, `Seller`, `Bidder`) kết nối đồng thời tới một máy chủ trung tâm để tạo phiên đấu giá, đặt giá theo thời gian thực, nhận thông báo đẩy tức thì, tự động gia hạn chống đặt giá phút chót, đấu giá tự động và lưu trữ dữ liệu bền vững xuống đĩa.

### Sơ đồ kiến trúc phân tầng (Client–Server & MVC)

```text
+-------------------------------------------------------------------+
|                   AUCTION-CLIENT (JavaFX - MVC)                   |
|  [FXML Views & CSS]  <-->  [Controllers]  <-->  [Client Service]  |
|  - Đăng nhập / Đăng ký     - Quản lý màn hình   - Gửi Request     |
|  - Phòng đấu giá           - Platform.runLater  - Nhận Push Event |
|  - Biểu đồ giá LineChart   - Form Auto-Bidding                    |
+---------------------------------+---------------------------------+
                                  |  TCP Socket (Port 8888)
                                  |  ObjectInputStream / ObjectOutputStream
                                  v
+-------------------------------------------------------------------+
|                      AUCTION-SERVER (Java 17)                     |
|  [Network Layer]      AuctionServer  -->  ClientHandler (Thread)  |
|                                               |                   |
|  [Business Layer]     AuctionManager (ReentrantLock + Scheduler)  |
|                       + AutoBidEngine (PriorityQueue)             |
|                       + Anti-sniping (Gia hạn endTime tự động)    |
|                       + AuctionObserver (Broadcast Push Events)   |
|                                               |                   |
|  [Persistence Layer]  StorageManager (Binary Serialization)       |
|                       + Atomic Write (.tmp -> .dat)               |
|                       + Auto Backup & Recovery (.bak)             |
|                       + JVM Shutdown Hook (Graceful Shutdown)     |
+-------------------------------------------------------------------+
```

### Cấu trúc dự án đa module

```text
Auction-System-LTNC/
├── pom.xml                           # Cấu hình Maven cha, Checkstyle, JaCoCo, JUnit 5
├── .github/workflows/ci.yml          # GitHub Actions CI/CD tự động build & kiểm thử
├── docs/E2E_TEST_CHECKLIST.md        # Kịch bản kiểm thử thủ công & bảng nghiệm thu E2E
├── auction-server/                   # Module Máy chủ & Logic nghiệp vụ
│   ├── src/main/java/ddc/server/
│   │   ├── dao/                      # StorageManager (lưu/đọc .dat, sao lưu .bak)
│   │   ├── exception/                # Các ngoại lệ nghiệp vụ đấu giá
│   │   ├── factory/                  # Factory khởi tạo thực thể (User/Item)
│   │   ├── manager/                  # AuctionManager, AuctionScheduler, AutoBidEngine
│   │   ├── model/                    # Auction, Bid, AutoBidConfig, User, Item
│   │   ├── network/                  # AuctionServer, ClientHandler, Request, Response
│   │   ├── observer/                 # Giao diện & cơ chế thông báo thời gian thực
│   │   └── util/                     # Tiện ích xác thực & định dạng
│   └── src/test/java/ddc/server/     # Unit Test & MultiClientIntegrationTest
└── auction-client/                   # Module Giao diện người dùng (JavaFX MVC)
    └── src/main/
        ├── java/client/              # HelloApplication, Controller, Service
        └── resources/client/         # Các tệp giao diện FXML & CSS
```

### Các Design Patterns & Kỹ thuật nâng cao đã áp dụng

| Mẫu thiết kế / Kỹ thuật | Vị trí áp dụng | Vai trò trong hệ thống |
| :--- | :--- | :--- |
| **Client–Server (Multi-threaded TCP)** | `AuctionServer`, `ClientHandler` | Tiếp nhận nhiều Client đồng thời bằng `ExecutorService`, giao tiếp qua `Request`/`Response` tuần tự hóa. |
| **MVC (Model – View – Controller)** | `auction-client` (FXML, Controller, Service) | Tách biệt giao diện hiển thị, luồng xử lý sự kiện người dùng và giao tiếp mạng. |
| **Singleton** | `AuctionManager` | Quản lý tập trung duy nhất danh sách người dùng và phiên đấu giá trên Server. |
| **Factory Method** | `ddc.server.factory` | Đóng gói quá trình khởi tạo các loại đối tượng `User` và `Item` đa hình. |
| **Observer Pattern** | `ddc.server.observer`, `AuctionServer.broadcast()` | Đẩy sự kiện `PUSH_BID_UPDATE`, `PUSH_AUCTION_CLOSED` theo thời gian thực tới mọi Client đang kết nối. |
| **DAO / Atomic Persistence** | `StorageManager` | Ghi file nguyên tử qua tệp tạm `.tmp`, sao lưu dự phòng `.bak`, tự phục hồi khi hỏng dữ liệu và lưu êm ái qua Shutdown Hook. |
| **Concurrency Control** | `ReentrantLock`, `ScheduledExecutorService` | Chống race condition khi nhiều Bidder cùng đặt giá và tự động đóng phiên khi hết giờ. |
| **Anti-sniping Algorithm** *(Nâng cao)* | `Auction`, `AuctionManager` | Tự động gia hạn thời gian kết thúc phiên (+60 giây) nếu có lượt đặt giá hợp lệ trong 30 giây cuối. |
| **Auto-Bidding Engine** *(Nâng cao)* | `AutoBidConfig`, `AutoBidEngine` | Sử dụng `PriorityQueue` (ưu tiên `maxBid` cao nhất, cùng mức ưu tiên đăng ký sớm hơn) để tự động nâng giá theo bước giá cấu hình. |
| **Realtime LineChart & UX Polish** *(Nâng cao)* | `auction-client` (FXML, CSS, Controller) | Cập nhật biểu đồ biến động giá trực tiếp theo thời gian thực qua `Platform.runLater()` và chuẩn hóa màu sắc trạng thái phiên. |

---

## 2. Hướng dẫn Cài đặt & Chạy hệ thống

### Yêu cầu môi trường
* **Java Development Kit (JDK):** Phiên bản **17** trở lên (`java -version`).
* **Apache Maven:** Phiên bản **3.8** trở lên (`mvn -version`).
* **Cổng mạng:** Đảm bảo cổng mặc định **`8888`** trên `localhost` đang trống.

### Bước 1: Clone mã nguồn và biên dịch toàn bộ dự án

```bash
git clone [https://github.com/25020790-cloud/Auction-System-LTNC.git](https://github.com/25020790-cloud/Auction-System-LTNC.git)
cd Auction-System-LTNC
mvn clean install -DskipTests
```

### Bước 2: Chạy máy chủ (`AuctionServer`)

* **Cách 1 — Chạy bằng dòng lệnh Maven:**
  ```bash
  mvn -pl auction-server exec:java -Dexec.mainClass="ddc.server.network.AuctionServer"
  ```
* **Cách 2 — Chạy trực tiếp trên IDE (IntelliJ IDEA / VS Code):**
  Mở tệp `auction-server/src/main/java/ddc/server/network/AuctionServer.java` và chạy phương thức `main`.

> Khi thành công, màn hình console sẽ hiển thị: `Auction server is listening on port 8888`. Dữ liệu mẫu mặc định sẽ được tự động khởi tạo trong thư mục `auction-server/data/` nếu chưa tồn tại.

### Bước 3: Chạy ứng dụng khách (`ClientApp`)

Mở một hoặc nhiều cửa sổ Terminal mới (có thể mở **3 cửa sổ** cho 1 Seller và 2 Bidder để demo đa Client) và chạy:

```bash
mvn -pl auction-client javafx:run
```

*(Hoặc chạy trực tiếp lớp khởi chạy JavaFX `client.HelloApplication` trong module `auction-client` từ IDE.)*

### Bước 4: Chạy kiểm thử tự động, Checkstyle & đo độ phủ JaCoCo

```bash
mvn clean verify checkstyle:check
```

* **Báo cáo độ phủ JaCoCo** được sinh tự động tại: `auction-server/target/site/jacoco/index.html`.
* **Kết quả kiểm thử CI mới nhất (nhánh `dev`):** `BUILD SUCCESS` trên 3/3 module, **0 Checkstyle violations**, độ phủ JaCoCo đạt **83% Instruction Coverage** và **65% Branch Coverage** (vượt ngưỡng yêu cầu $\ge 60\%$).

---

## 3. Danh sách Tài khoản & Dữ liệu mẫu (Kiểm thử nhanh)

Khi khởi chạy `AuctionServer` lần đầu, `StorageManager` tự động tạo sẵn bộ tài khoản và phiên đấu giá mẫu sau để giảng viên kiểm thử ngay mà không cần đăng ký thủ công:

### Tài khoản mẫu

| Vai trò | Tên đăng nhập (`username`) | Mật khẩu (`password`) | Email | Số dư / Quyền hạn |
| :--- | :--- | :--- | :--- | :--- |
| **Admin** | `admin` | `admin123` | `admin@ddc.vn` | `SUPER_ADMIN` |
| **Seller** | `seller1` | `123456` | `seller1@ddc.vn` | Người bán mẫu |
| **Bidder 1** | `bidder1` | `123456` | `bidder1@ddc.vn` | `50,000,000 VNĐ` |
| **Bidder 2** | `bidder2` | `123456` | `bidder2@ddc.vn` | `80,000,000 VNĐ` |

### Phiên đấu giá mẫu khởi tạo sẵn (trạng thái `RUNNING`)

| Mã phiên | Sản phẩm | Danh mục | Giá khởi điểm | Thời lượng mặc định |
| :--- | :--- | :--- | ---: | :--- |
| `AUC-01` | MacBook Pro M3 (16GB RAM, 512GB SSD) | `Electronics` | `25,000,000 VNĐ` | 24 giờ |
| `AUC-02` | Tranh Sơn Dầu Phố Cổ (Bùi Xuân Phái) | `Art` | `10,000,000 VNĐ` | 48 giờ |
| `AUC-03` | Vespa Sprint 150 (Piaggio 2024) | `Vehicle` | `45,000,000 VNĐ` | 72 giờ |

---

## 4. Kịch bản Demo trực tiếp (1 Server + 3 Client)

1. Khởi chạy 1 `AuctionServer` và 3 cửa sổ Client đăng nhập bằng `seller1`, `bidder1`, `bidder2`.
2. **Đấu giá thời gian thực:** `bidder1` và `bidder2` lần lượt đặt giá trên `AUC-01`; quan sát mức giá, lịch sử bid và **biểu đồ biến động giá (LineChart)** cập nhật tức thì trên cả 3 cửa sổ.
3. **Auto-Bidding:** `bidder1` và `bidder2` cài đặt `maxBid` và `increment`; hệ thống tự động cạnh tranh giá theo thứ tự ưu tiên mà không vượt trần `maxBid`.
4. **Anti-sniping:** Đặt giá khi phiên còn dưới 30 giây cuối; quan sát đồng hồ đếm ngược tự động gia hạn thêm 60 giây trên mọi Client.
5. **Chịu lỗi & Bền vững dữ liệu:** Tắt ngang 1 cửa sổ Bidder (Server vẫn chạy ổn định), sau đó dừng `AuctionServer` để kích hoạt Shutdown Hook và bật lại để xác nhận toàn bộ dữ liệu được khôi phục nguyên vẹn từ `.dat`/`.bak`.

---

## 5. Bảng phân công & Đóng góp của 5 thành viên

| STT | Thành viên | Vai trò | Nhiệm vụ & Đóng góp chính |
| :---: | :--- | :--- | :--- |
| 1 | **Dương Danh Phát** | **Backend 1** *(CI/CD, Kiểm thử & Tài liệu)* | Cấu hình Maven đa module, Checkstyle (`google_checks.xml`), JaCoCo ($\ge 60\%$) và GitHub Actions CI/CD; viết bộ kiểm thử tích hợp đa Client (`MultiClientIntegrationTest`), tài liệu kiểm thử `docs/E2E_TEST_CHECKLIST.md`, hoàn thiện `README.md` và tổng kiểm thử trước bảo vệ. |
| 2 | **Nguyễn Duy Thành** | **Backend 2** *(Nghiệp vụ lõi & Anti-sniping)* | Xây dựng mô hình nghiệp vụ `Auction`, `AuctionManager`, `AuctionScheduler`, đồng bộ hóa đa luồng bằng `ReentrantLock`, xử lý vòng đời phiên đấu giá và triển khai tính năng nâng cao **Anti-sniping Algorithm**. |
| 3 | **Tân Nguyễn** | **Backend 3** *(Mạng Socket & Auto-Bidding)* | Thiết kế kiến trúc mạng TCP (`AuctionServer`, `ClientHandler`, giao thức `Request`/`Response`), cơ chế `AuctionObserver` broadcast thời gian thực, xử lý sự cố mạng và triển khai tính năng nâng cao **Auto-Bidding (`AutoBidEngine`)**. |
| 4 | **Đan Dương** | **Database / Persistence** | Thiết kế `StorageManager` lưu trữ nhị phân bằng Atomic Write (`.tmp` $\to$ `.dat`), dữ liệu mẫu mặc định, sao lưu/phục hồi tự động từ `.bak`, Shutdown Hook và đảm bảo tương thích `Serializable` cho các mô hình mới. |
| 5 | **Trần Khánh Văn** | **Frontend** *(JavaFX MVC & Realtime Chart)* | Xây dựng toàn bộ giao diện JavaFX (`FXML`, `Controller`, `Client Service`), hoàn thiện trải nghiệm UX/CSS và triển khai tính năng nâng cao **Realtime LineChart** cùng giao diện điều khiển Auto-Bidding & đồng hồ đếm ngược. |