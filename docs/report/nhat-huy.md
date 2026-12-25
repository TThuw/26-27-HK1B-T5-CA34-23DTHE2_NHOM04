# Quản lý phòng, thành viên và phân phối tin nhắn

**Nguyễn Nhật Huy · 2380600853 · 23DTHE2 · Nhóm 04**

Báo cáo cá nhân NH06 · [Issue #23](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/23) · 25/12/2026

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
