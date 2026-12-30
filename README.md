# GroupChat – Nhóm 04

**Đề tài:** Ứng dụng Chat Nhóm (Group Chat) với Quản lý Phòng và Lịch sử Tin nhắn  
**Học phần:** Lập trình mạng máy tính – HUTECH  
**Lớp:** 23DTHE2 · Nhóm 04 · **GVHD:** ThS. Nguyễn Lê Văn

## 1. Giới thiệu

GroupChat là ứng dụng desktop Java Swing theo mô hình Client–Server, sử dụng TCP Socket và thông điệp JSON theo từng dòng (UTF-8). Server quản lý phiên đăng nhập, danh sách phòng, thành viên và phân phối tin nhắn. SQLite lưu phòng và lịch sử tin nhắn để truy xuất lại khi kết nối hoặc khởi động Server.

### Chức năng chính

- Đăng nhập bằng nickname, kiểm tra nickname trùng.
- Tạo, liệt kê và tham gia/rời phòng; cập nhật danh sách thành viên.
- Trao đổi tin nhắn trong phòng, tách biệt tin nhắn giữa các phòng.
- Lưu và tải lịch sử tin nhắn; đồng bộ tin nhắn theo ID.
- Xử lý lỗi giao thức, ngắt kết nối và dọn dẹp phiên.
- Hỗ trợ nhiều Client trên cùng máy hoặc kết nối qua mạng có đường đi TCP đến Server.

## 2. Thành viên và phân công

| MSSV | Họ tên | Phần việc chính | Pull Request |
|---|---|---|---|
| 2380602184 | Đặng Minh Thư | Kiến trúc, TCP Server, giao thức, quản lý phiên, tích hợp và kiểm thử, báo cáo Server Core | #27, #28, #31, #34, #44, #48, #51 |
| 2380602195 | Nguyễn Thị Anh Thư | Client TCP, LoginFrame, RoomListFrame, điều phối Client, kiểm thử Client, báo cáo | #30, #33, #38, #43, #49, #50 |
| 2380600853 | Nguyễn Nhật Huy | Quản lý phòng, thành viên, phân phối tin nhắn và kiểm thử, báo cáo | #32, #35, #36, #40, #41, #42 |
| 2380612877 | Nguyễn Hoàng Huy | SQLite, lịch sử tin nhắn, ChatFrame, kiểm thử và báo cáo | #29, #37, #39, #45, #46, #47 |

Chi tiết quá trình phát triển và review được lưu trong Issues và Pull Requests của repository.

## 3. Công nghệ và cấu trúc

- Java 21 (Maven compiler release 21); có thể dùng JDK 21/22 để build.
- Maven, Swing, TCP Socket, Gson, SQLite JDBC, JUnit 5, NetBeans.
- Cổng TCP mặc định: **5000**.
- Package gốc: `vn.edu.hutech.groupchat`.

| Package | Vai trò |
|---|---|
| `common` | Model và giao thức JSON |
| `server` | Server Socket, ClientHandler, RequestRouter, UserManager |
| `server.room` | Quản lý phòng, thành viên, phân phối tin nhắn |
| `server.storage` | Lưu trữ phòng và lịch sử SQLite |
| `client` | ChatClient, điều phối và giao diện đăng nhập/danh sách phòng |
| `client.chat` | Giao diện trò chuyện |

## 4. Hướng dẫn chạy bằng NetBeans

1. Clone repository, chuyển sang nhánh `main` và cập nhật bản mới nhất. Mở thư mục chứa `pom.xml` bằng NetBeans (Maven Project).
2. Chọn **Clean and Build** để tải dependency, biên dịch và chạy kiểm thử.
3. Trong Source Packages, tìm `vn.edu.hutech.groupchat.server.ChatServer`, nhấn chuột phải vào `ChatServer.java` rồi chọn **Run File** (Shift+F6). Chờ log báo TCP Server đang chạy tại cổng 5000. Server chạy nền, không có cửa sổ GUI riêng.
4. Tìm `vn.edu.hutech.groupchat.client.ClientMain`, chọn **Run File**. Nhập IP Server và nickname. Nếu chạy cùng máy, dùng IP `127.0.0.1`.
5. Chạy thêm `ClientMain.java` để mở Client thứ hai; chọn nickname khác. Tạo phòng, cùng tham gia phòng và thử gửi tin nhắn; tạo thêm phòng để kiểm tra sự tách biệt.
6. Khi kiểm thử hai máy, dùng địa chỉ IP Server mà máy Client truy cập được: IP LAN cùng mạng hoặc IP Tailscale của máy Server (nếu đã cấu hình mạng riêng). Kiểm tra TCP 5000 và quyền tường lửa; chỉ mở quyền truy cập cần thiết trong mạng thử nghiệm.
7. Đóng Client và dừng tiến trình Server khi kết thúc. Không xóa dữ liệu SQLite nếu muốn kiểm tra phục hồi lịch sử sau restart.

## 5. Build và kiểm thử

Tại thư mục repository:

```bash
mvn clean test
mvn clean package
```

Hoặc sử dụng Maven goals/Clean and Build trong NetBeans.

### Kiểm thử TCP thực tế

Khởi chạy `ChatServer.java` trước (cổng 5000), rồi mở Windows PowerShell ở thư mục repository:

```powershell
.\docs\testing\MT05-TCP-Test.ps1
```

Script sử dụng TCP localhost, tạo hai phòng kiểm thử riêng, không thay đổi mã nguồn hay thiết lập hệ thống. Nếu PowerShell chặn chạy script, có thể chạy với chính sách chỉ áp dụng cho tiến trình mới:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\docs\testing\MT05-TCP-Test.ps1
```

### Kết quả đã xác nhận

| Phạm vi | Kết quả |
|---|---|
| Maven Clean and Build trên main sau merge MT05 (29/12/2026) | 74/74 PASS; 0 failures, 0 errors, 0 skipped; BUILD SUCCESS |
| TCP localhost trên main (29/12/2026) | 12/12 PASS |
| GUI và nghiệp vụ trong MT05 | 9/9 PASS |
| Khôi phục kết nối / restart trong MT05 | 3/3 PASS |
| Hai máy qua Tailscale trong MT05/AT05 | 7/7 PASS |

Kết quả mạng riêng Tailscale không được xem là kết quả thử nghiệm LAN vật lý. Script TCP localhost cũng không thay thế kiểm thử GUI hoặc restart thực tế.

## 6. Tài liệu

- [Kiến trúc và đặc tả giao thức](docs/protocol.md)
- [Báo cáo tích hợp MT05](docs/testing/mt05.md)
- [Kiểm thử Client AT05](docs/testing/at05.md)
- [Kiểm thử phòng NH05](docs/testing/nh05.md)
- [Báo cáo Server Core – Đặng Minh Thư](docs/report/minh-thu.md)
- [Báo cáo Client Core – Nguyễn Thị Anh Thư](docs/report/anh-thu.md)
- [Báo cáo quản lý phòng – Nguyễn Nhật Huy](docs/report/nhat-huy.md)
- [Báo cáo SQLite và Chat UI – Nguyễn Hoàng Huy](docs/HH06-SQLite-va-Chat-UI-Nguyen-Hoang-Huy.md)

## 7. Hạn chế

Ứng dụng phục vụ phạm vi học tập: nickname không phải cơ chế xác thực an toàn; chưa có TLS, cơ chế tái kết nối tự động hay triển khai Internet công cộng. Kiểm thử Tailscale đã xác nhận kết nối hai máy trong mạng riêng; chưa dùng kết quả đó để suy ra LAN vật lý hoặc hiệu năng tải lớn.
