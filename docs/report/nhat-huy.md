# Quản lý phòng, thành viên và phân phối tin nhắn

**Nguyễn Nhật Huy · 2380600853 · 23DTHE2 · Nhóm 04**

Báo cáo cá nhân NH06 · [Issue #23](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/23) · 25/12/2026 · Cập nhật ngày 29/12/2026

## 1. Phạm vi và mô hình dữ liệu

Phần việc của tôi bắt đầu khi `RequestRouter` chuyển yêu cầu của một phiên đã đăng nhập đến `RoomManager.handle`. Tôi quản lý phòng và thành viên trong bộ nhớ, gọi repository để đọc hoặc lưu dữ liệu, rồi đưa phản hồi vào hàng đợi từng phiên. Server Core phụ trách đăng nhập, định tuyến và socket. Module lưu trữ thực hiện truy vấn SQLite. Client hiển thị dữ liệu nhận được.

| Thành phần trong `server.room` | Dữ liệu và trách nhiệm |
| --- | --- |
| `ChatRoom` | Giữ mã, tên phòng và các phiên theo `sessionId`. Lấy số thành viên từ kích thước tập phiên. Chụp danh sách người nhận và sắp xếp biệt danh khi trả danh sách. |
| `RoomManager` | Tra phòng bằng `byId`, tra phòng hiện tại của từng phiên bằng `roomBySession`. Điều phối yêu cầu và cập nhật cả hai cấu trúc trong cùng một khóa. |
| `MessageDispatcher` | Lưu tin, lấy bản ghi đã có ID, phân phối cho các phiên thuộc phòng và gắn đúng `requestId`. |

Một phiên chỉ ở tối đa một phòng. Ví dụ, khi B đang ở Java, bảng tra ngược của B trỏ tới Java và danh sách phiên Java chứa đúng B. Nếu B yêu cầu vào DB, server trả `ALREADY_IN_ROOM`. B phải rời Java trước. Khi khởi động lại, server tải phòng từ kho dữ liệu và bắt đầu với 0 thành viên trực tuyến. Nếu tải thất bại, manager giữ trạng thái đang có.

## 2. Tạo, tham gia và rời phòng

**Tạo và liệt kê.** Manager loại khoảng trắng hai đầu, từ chối tên trống, quá 50 ký tự hoặc chứa ký tự điều khiển. Việc so trùng dùng `Locale.ROOT` để bỏ qua khác biệt hoa thường. Chỉ sau khi repository tạo thành công, manager mới dùng mã do repository trả về để thêm phòng vào bộ nhớ. Người tạo vẫn ở trạng thái cũ. `LIST_ROOMS` trả danh sách kèm số phiên hiện tại.

**Tham gia.** Manager kiểm tra phòng và trạng thái phiên, đọc lịch sử theo thứ tự ID tăng dần, rồi thêm phiên. Người mới nhận `JOIN_OK` kèm danh sách thành viên, tiếp đến là các lô `HISTORY` tối đa 100 tin cùng mã yêu cầu. Lịch sử rỗng vẫn có lô số 0 với `done=true`. Lỗi đọc xảy ra trước khi thêm phiên. Trong NH04, nếu hàng đợi từ chối `JOIN_OK` hoặc một lô lịch sử, manager gỡ phiên và không công bố lần tham gia đó.

**Quản lý thành viên.** Manager kiểm tra đúng phiên trong đúng phòng trước khi xử lý `LIST_MEMBERS`, `GET_HISTORY`, `SEND_MESSAGE` hoặc `LEAVE_ROOM`. Yêu cầu sai phòng trả `NOT_IN_ROOM`. `LIST_MEMBERS` hợp lệ trả `MEMBERS` cùng mã yêu cầu. Bảng dưới mô tả các thay đổi ở NH04 khi A đang có mặt trong Java và C ở DB.

| Thao tác của B | B nhận | A nhận theo thứ tự | C nhận từ Java |
| --- | --- | --- | --- |
| Vào Java | JOIN_OK, HISTORY | ROOM_EVENT (JOINED), MEMBERS gồm A và B | Không có |
| Rời Java | LEAVE_OK | ROOM_EVENT (LEFT), MEMBERS chỉ còn A | Không có |
| Mất kết nối khi đang ở Java | Không gửi LEAVE_OK | ROOM_EVENT (DISCONNECTED), MEMBERS chỉ còn A | Không có |

Các thông báo chủ động có `requestId=null`. Sau khi gỡ B, lần gọi `disconnect` tiếp theo không tìm thấy phòng của B nên không phát lại sự kiện. Phòng trống vẫn tồn tại cùng lịch sử.

## 3. Phân phối tin và đồng bộ đa luồng

Ví dụ A gửi một tin tại Java. Sau khi kiểm tra tư cách thành viên và nội dung từ 1 đến 1.000 ký tự, không toàn khoảng trắng, server lấy biệt danh từ phiên và thời điểm từ đồng hồ server. `MessageDispatcher` gọi `saveMessage` trước khi gửi. Nếu ghi lỗi, A nhận `STORAGE_ERROR`, B không nhận tin. Nếu ghi thành công, A và B nhận cùng bản ghi `NEW_MESSAGE` đúng một lần trong phép thử. A giữ mã yêu cầu gốc để đối chiếu, B nhận mã rỗng (`null`). C ở DB không nằm trong danh sách người nhận.

`initialize`, `handle` và `disconnect` dùng `synchronized` trên cùng đối tượng manager. Khi B vào đúng lúc A gửi, có hai khả năng.

- A giữ khóa trước. Tin đã lưu nằm trong lịch sử của B. Lúc A gửi, B chưa là thành viên nên không có bản trực tiếp cho B.
- B giữ khóa trước. B nhận đủ các lô lịch sử trong hàng đợi trước khi A được xử lý. Tin của A tới sau lô cuối dưới dạng `NEW_MESSAGE`.

Cách sắp thứ tự này tránh khoảng trống hoặc bản trùng tại ranh giới giữa lịch sử và tin mới. Phương thức `send` chỉ đưa dữ liệu vào hàng đợi. Luồng ghi của Server Core thực hiện I/O socket bên ngoài khóa. Quy tắc giao tiếp được mô tả trong [đặc tả chung](../protocol.md).

## 4. Kiểm thử và minh chứng

**Nhánh báo cáo NH06.** Tôi chạy **Clean** rồi **Test** trên NetBeans 22. Toàn dự án đạt **49/49** như đã ghi trong [mô tả PR #42](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/42). Nhánh này chỉ bổ sung tài liệu. Các lượt dưới đây dùng những phiên bản mã khác nhau nên số bài kiểm thử cũng khác nhau.

**Các nhánh chức năng ngày 25/12/2026.** Tôi đối chiếu các nhánh trên cùng nền `main` tại `ef1d5fb`. Môi trường chạy gồm Windows, Apache NetBeans IDE 22, JDK 22 và Maven với `release 21`. Chạy **Test** trên project GroupChat (Alt+F6) hoặc `mvn clean test` tại thư mục chứa `pom.xml`. Tổng số bên dưới tính cho toàn dự án trong từng lượt chạy, bao gồm cả bài kiểm thử của các thành viên khác.

| Mã được kiểm tra | Các bài thuộc module phòng | Toàn dự án | Lỗi / thất bại / bỏ qua |
| --- | --- | ---: | ---: |
| NH04 · `6d5249a` | RoomManagerTest 5, RoomFlowTest 11 | 53/53 | 0 / 0 / 0 |
| NH05 · `a68e1f8` | RoomManagerTest 5, RoomFlowTest 7, RoomConcurrencyTest 6 | 55/55 | 0 / 0 / 0 |
| Ghép cục bộ NH04 và NH05 | RoomManagerTest 5, RoomFlowTest 11, RoomConcurrencyTest 6 | 59/59 | 0 / 0 / 0 |

Hai nhánh tách riêng từ `main`. Lượt ghép cục bộ dùng hai tệp mã và kiểm thử của NH04 trên nhánh NH05 để kiểm tra tương thích trước khi review. Cả 22 bài của module phòng đều đạt trong lượt này.

**Kiểm thử độc lập NH05 ngày 26/12/2026.** Nguyễn Hoàng Huy kiểm tra riêng nhánh NH05 tại `d908fac` và ghi nhận **55/55** bài đạt. Sau khi ghép NH05 với `main` tại `364b4b6`, Hoàng Huy chạy lại bản ghép cục bộ `a5efab4` trên NetBeans 22 lúc 02:15. Kết quả **59/59 PASS**, gồm 6/6 bài `RoomConcurrencyTest`, không có lỗi, thất bại hay bài bị bỏ qua. Đây là lượt xác minh độc lập cho PR #41, tách biệt với lượt tôi ghép ngày 25/12 và lượt 49/49 của NH06. Xem [nhận xét kiểm thử](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/41#pullrequestreview-6509819556) và [ảnh NetBeans gốc](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/41#issuecomment-8074358219).

Các bài kiểm thử dùng thành phần giả lập (mock) và chạy trên máy cục bộ (localhost). Kết quả chỉ xác nhận các tình huống đã thử trong phạm vi này.

### Ba tình huống cần đối chiếu

1. **Cách ly hai phòng.** A và B ở Java, C ở DB. A và B cùng gửi 50 tin mỗi người. Mỗi bên nhận đủ 100 tin theo thứ tự đã lưu và C nhận 0 tin từ Java. Gửi sai phòng bị từ chối, kho dữ liệu không phát sinh bản ghi sai.
2. **Vào phòng khi có tin mới.** Kho có sẵn 105 tin. A gửi thêm 20 tin trong lúc B vào, rồi gửi 1 tin khi hai thao tác đã xong. Ghép hai lô lịch sử với các tin trực tiếp tại B cho đúng 126 bản ghi theo thứ tự lưu, kể cả khi số tin trong lô thứ hai thay đổi.
3. **Rời phòng và mất kết nối.** B vào rồi rời 20 lần khi A gửi 40 tin. Sau lượt chạy, mỗi phòng còn một người. Ở bài riêng, gọi ngắt kết nối hai lần chỉ tạo một lần thay đổi thành viên. Phép thử với SQLite xác nhận tin vẫn còn sau khi phòng trống.

**Hình 1. NH04 trên NetBeans, 53 bài đạt.** [Xem PR #40](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/40)

![NetBeans chạy NH04 với 11 bài RoomFlowTest và 53 bài toàn dự án](https://github.com/user-attachments/assets/0e610d59-dc2a-4ff7-97cc-2451602c8129)

**Hình 2. NH05 trên NetBeans, 55 bài đạt.** [Xem PR #41](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/41)

![NetBeans chạy NH05 với 6 bài RoomConcurrencyTest và 55 bài toàn dự án](https://github.com/user-attachments/assets/b5b47171-ff9d-4be8-b269-5528ac4f2bc4)

## 5. Khó khăn và giới hạn

- Hai luồng có thể giành khóa theo thứ tự khác nhau. Vì vậy tôi so sánh chuỗi tin mà mỗi phiên nhận được với thứ tự lưu thực tế. Trong lần thử đầu, bài tạo trùng tên hết thời gian chờ. Sau khi chuẩn bị hai yêu cầu trước khi cho hai luồng chạy, cả sáu bài NH05 đạt trong bốn lượt chạy riêng liên tiếp, giữ nguyên giới hạn chờ.
- Khóa chung giúp kiểm soát thứ tự nhưng một truy vấn lịch sử chậm có thể làm phòng khác chờ. Nếu tăng quy mô, cần đo độ trễ và kiểm tra lại tính nhất quán giữa hai bảng tra trước khi chia khóa theo phòng.
- NH05 dùng phiên và kho giả lập để chủ động tạo cạnh tranh. RoomFlowTest dùng SQLite tạm và mô phỏng ngắt phiên bằng `disconnect`. Các phép thử này chưa đo hiệu năng LAN, mất gói hay khả năng chịu tải của nhiều máy thật. Việc đưa tin vào hàng đợi thành công cũng chưa chứng minh thiết bị từ xa đã hiển thị tin.

## 6. Đối chiếu công việc trên GitHub

Đối chiếu ngày 29/12/2026. PR #40 đã được merge vào `main` tại `364b4b6`, PR #41 tại `aeb326d`.

| Phần việc | Issue | Pull Request | Trạng thái |
| --- | --- | --- | --- |
| NH01 · Mô hình phòng và thành viên | [#4](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/4) | [#32](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/32) | Đã vào main |
| NH02 · Tạo, liệt kê, vào và rời phòng | [#8](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/8) | [#35](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/35) | Đã vào main |
| NH03 · Lưu và phân phối tin | [#9](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/9) | [#36](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/36) | Đã vào main |
| NH04 · Danh sách thành viên và sự kiện | [#14](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/14) | [#40](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/40) | Đã vào main |
| NH05 · Kiểm thử nhiều phòng và cạnh tranh thao tác | [#19](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/19) | [#41](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/41) | Đã vào main |
