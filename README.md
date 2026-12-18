# 26-27-HK1B-T5-CA34-23DTHE2_NHOM04
Ứng dụng Chat Nhóm với Quản lý Phòng và Lịch sử Tin nhắn – Nhóm 04.

## Giới thiệu

Đồ án môn Lập trình mạng - Nhóm 04.

Ứng dụng Chat Nhóm được phát triển theo mô hình Client-Server,
hỗ trợ quản lý phòng chat, trao đổi tin nhắn thời gian thực
và lưu trữ lịch sử tin nhắn.

## Công nghệ sử dụng

- Java 21
- Apache Maven
- Java Swing
- TCP Socket
- Gson
- SQLite
- JUnit 5
- Apache NetBeans

## Cấu trúc mã nguồn

Package gốc: `vn.edu.hutech.groupchat`

| Package | Vai trò |
|---|---|
| common | Model dữ liệu và giao thức truyền thông |
| server | Quản lý kết nối và xử lý yêu cầu |
| server.room | Quản lý phòng chat |
| server.storage | Lưu trữ dữ liệu SQLite |
| client | Kết nối và điều khiển giao diện Client |
| client.chat | Giao diện phòng chat |

## Yêu cầu môi trường

- JDK 21 hoặc JDK 22, biên dịch tương thích Java 21.
- Maven 3.8 trở lên.
- Apache NetBeans.

## Build và kiểm thử

Sử dụng `mvn clean test` để biên dịch và chạy kiểm thử.

Sử dụng `mvn clean package` để đóng gói dự án.

Có thể thực hiện các Maven goal tương ứng trong NetBeans.

## Trạng thái phát triển

Dự án đang trong giai đoạn xây dựng nền tảng và hợp đồng API.
Các chức năng nghiệp vụ sẽ được triển khai theo từng milestone.

## Tài liệu kỹ thuật

Đặc tả kiến trúc và giao thức truyền thông:
`docs/protocol.md`.