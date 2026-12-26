# HH06 – BÁO CÁO CÁ NHÂN SQLITE VÀ CHAT UI
**Môn:** Lập trình mạng máy tính | Nhóm 04
**Sinh viên:** Nguyễn Hoàng Huy – 2380612877
**Phạm vi:** SQLite, lịch sử tin nhắn và giao diện phòng chat
**Cập nhật:** 26/12/2026 (23:24 VN). Bản báo cáo chờ Huy kiểm tra và xác nhận; số liệu có nguồn, không tính các module chưa merge là đã nghiệm thu.

## 1. Mục tiêu và phân công
- HH01 (#6): xây dựng SqliteStore và kiểm tra lưu bền.
- HH02 (#12): ChatFrame/ChatPanel, gửi nhận và rời phòng qua ClientController.
- HH03 (#16): lịch sử đầy đủ, đúng thứ tự, chống trùng và restart server.
- HH04 (#17): MemberListPanel, thông báo trạng thái, bố cục và kiểm thử. PR #45 đã mở, head 79aab5d, chờ Minh Thư review; chưa merge.
- HH05 (#21): nhánh riêng 535b36f từ main 41774f4; 60/60 kiểm thử trên NetBeans, 5/5 ca mới. QA hợp nhất 67/67, chờ mở PR và review; chưa đóng Issue.

## 2. Cấu trúc cơ sở dữ liệu SQLite
Cơ sở dữ liệu mặc định của server: data/groupchat.db. SqliteStore khởi tạo hai bảng và một chỉ mục. SQLite là phần lưu trữ phía server, giao diện không truy cập trực tiếp.

| Bảng | Cột | Ràng buộc / mục đích |
|---|---|---|
| rooms | id | INTEGER PRIMARY KEY AUTOINCREMENT |
| rooms | name | TEXT NOT NULL, tên hiển thị |
| rooms | name_key | TEXT NOT NULL UNIQUE, tên chuẩn hóa chữ thường |
| messages | id | INTEGER PRIMARY KEY AUTOINCREMENT, ID do server/lưu trữ xác nhận |
| messages | room_id | INTEGER NOT NULL REFERENCES rooms(id) |
| messages | sender | TEXT NOT NULL |
| messages | content | TEXT NOT NULL |
| messages | sent_at | TEXT NOT NULL |

Quan hệ rooms 1–N messages. Chỉ mục idx_messages_room_id trên (room_id,id) hỗ trợ truy xuất lịch sử đúng phòng và thứ tự. Kết nối bật PRAGMA foreign_keys = ON và busy_timeout = 5000. Các thao tác ghi được bao transaction; thành công commit, lỗi rollback; ID được truy xuất cùng kết nối qua last_insert_rowid().

### 2.1. Sơ đồ quan hệ

```mermaid
erDiagram
    ROOMS ||--o{ MESSAGES : contains
    ROOMS {
        INTEGER id PK
        TEXT name
        TEXT name_key UK
    }
    MESSAGES {
        INTEGER id PK
        INTEGER room_id FK
        TEXT sender
        TEXT content
        TEXT sent_at
    }
```

Nguồn đối chiếu: [SqliteStore.java tại main 41774f4](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/blob/41774f40083298acc7650c9b42a431816b974f65/src/main/java/vn/edu/hutech/groupchat/server/storage/SqliteStore.java). Chỉ lưu thông tin phòng và tin nhắn; danh sách thành viên đang online là trạng thái phiên phía Server, không phải bảng users/members trong SQLite hiện tại.

## 3. Cơ chế trao đổi và lịch sử
1. Client gửi yêu cầu qua ClientController, server xác thực trạng thái phiên/phòng và xử lý yêu cầu. Giao diện không tạo socket riêng.
2. Khi gửi tin nhắn hợp lệ server lưu thông qua MessageRepository/SqliteStore, tin nhắn được hiển thị khi client nhận sự kiện xác nhận NEW_MESSAGE. Không tự thêm vào transcript khi bấm Gửi.
3. Đọc lịch sử theo room_id, ORDER BY id ASC; giao thức gửi lịch sử qua các batch HISTORY. Client chỉ mở quyền gửi sau done=true. ChatFrame lọc roomId trước khi chuyển ChatPanel.
4. ChatPanel dùng tập ID đã thấy để bỏ tin trùng và cấu trúc TreeMap offset để chèn đúng thứ tự ID, kể cả tin đến xen giữa lịch sử. Timestamp do server cung cấp được chuyển sang múi giờ máy khi hiển thị. Nội dung tiếng Việt vẫn lưu nguyên.
5. Khi server restart, thử nghiệm HH03 mở lại cùng database tạm và kiểm tra lịch sử phòng A (105 tin tiếng Việt, 2 batch) và phòng B (1 tin), không lẫn giữa phòng.

### 3.1. Luồng gửi và tải lịch sử
```mermaid
sequenceDiagram
    participant U as ChatFrame
    participant C as ClientController
    participant S as Server Router / RoomManager
    participant D as SqliteStore
    U->>C: Bấm Gửi
    C->>S: SEND_MESSAGE (roomId, content)
    S->>D: saveMessage (transaction)
    D-->>S: ID, timestamp đã lưu
    S-->>C: NEW_MESSAGE
    C-->>U: Hiển thị sau xác nhận
    U->>C: Tải lại lịch sử (AT04)
    C->>S: GET_HISTORY (roomId)
    S->>D: loadHistory, ORDER BY id ASC
    D-->>S: Danh sách của đúng phòng
    S-->>C: HISTORY (batchIndex, done)
    C-->>U: Hiển thị và mở gửi sau done
```

Luồng GET_HISTORY trên giao diện yêu cầu AT04 đã tích hợp. Nếu request lỗi giữa batch hoặc timeout, bản sửa b3cdef8 giữ lịch sử đã xác nhận, không hiển thị batch dở, bổ sung tin live và cho phép thử lại. Không suy luận dữ liệu database mất chỉ từ lỗi hiển thị UI.

## 4. Giao diện Java Swing
- ChatFrame: tên phòng/nickname, transcript, thành viên, ô nhập, Gửi, Rời phòng, Tải lại lịch sử, nhãn trạng thái. Đóng cửa sổ gọi ClientController.logout; reload gọi requestHistory; lỗi hiển thị bằng showError.
- ChatPanel: hiển thị người gửi, nội dung, thời gian; loại trùng; JOINED/LEFT/DISCONNECTED hiển thị thông báo hệ thống.
- MemberListPanel (HH04, PR #45 chưa merge): sở hữu DefaultListModel/JList và đếm thành viên; thay bằng snapshot server, giữ tên tiếng Việt, cập nhật rỗng và không tự suy ra thành viên từ thông báo. Không dùng socket/database.
- AT04 cung cấp nhận MEMBERS, ROOM_EVENT và xử lý reload đầy đủ; PR #43 đã được Huy Approve sau khi thử bản sửa b3cdef8, chưa merge tại mốc 23:16. HH04 không sửa ClientController hay code của thành viên khác; cần tích hợp đúng commit AT04 đã được review.

## 5. Kết quả và hình ảnh minh chứng
| Mốc | Kết quả ghi nhận | Nguồn |
|---|---|---|
| HH01 | 4/4 Maven, gồm dữ liệu tiếng Việt và lưu bền trên SQLite tạm | PR #29 |
| HH02 | 29/29 test riêng; 45/45 tích hợp; TCP localhost hai chiều, rời/vào lại và lịch sử | PR #37 |
| HH03 | 49/49 NetBeans; độc lập 12/12 TCP theo Minh Thư; 105 tin tiếng Việt, restart và cách ly phòng | PR #39 |
| HH04 | Head cục bộ 79aab5d: 56/56 NetBeans, HH04 3/3. Tích hợp AT04 b3cdef8 trên nhánh QA a2e526a: 60/60, gồm 1 ca TCP thật với Swing và server localhost (join, leave, disconnect, send/reload). | PR #45, đang chờ review |
| HH05 | 60/60 NetBeans; 5/5 ca mới, kiểm biên 0/100/101 tin, 3 lượt tải lại, cách ly phòng/restart, chống trùng và mất kết nối server thật | Nhánh 535b36f, Issue #21 |
| QA tích hợp | 67/67 NetBeans, main 41774f4 (MT04) + HH04 79aab5d + AT04 b3cdef8 + HH05 535b36f, QA head 9dcaa43. Ca TCP thật cập nhật thành viên và tải lại 3 lần, khóa gửi khi tải, không nhân đôi tin. | QA cục bộ riêng, 23:24:01 |
| AT04 (kiểm tra phụ thuộc, không tính là nhiệm vụ Huy) | Head b3cdef8: 56/56 NetBeans, AT04 3/3; minh chứng lỗi reload đã sửa | PR #43 |

### 5.1. Chi tiết kiểm thử HH05 trên main 41774f4

| Ca mới | Mục tiêu | Kết quả |
|---|---|---|
| HH05-01 | Lịch sử rỗng, đúng 100 tin, 101 tin; 3 lượt GET_HISTORY; số batch và ID | PASS |
| HH05-02 | Hai phòng, cùng nội dung khác ID, từ chối đọc sai phòng, restart SQLite, tải lại 3 lần | PASS |
| HH05-03 | 3 chu kỳ hiển thị, 106 tin đúng thứ tự, bỏ lặp ID, giữ nội dung trùng với ID khác | PASS |
| HH05-04 | JOINED/LEFT/DISCONNECTED đọc được khi tin lịch sử đến muộn | PASS |
| HH05-05 | Server TCP dừng thật khi đang chat: đóng UI cũ, về login và cảnh báo | PASS |

Nguồn: Hh05HistoryRepeatTest, Hh05RepeatedChatUiTest, Hh05DisconnectUiTest. NetBeans 22 / JDK 22 / Java release 21, 26/12/2026 23:20:21. 60/60 tổng, 0 lỗi, 0 bỏ qua; không phải kết quả kiểm thử nhiều máy. QA mới 67/67 lúc 23:24:01, 26,441 giây, tất cả PASS.

### Liên kết ảnh thật và phiếu công việc
- HH01 [Issue #6](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/6), [PR #29](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/29).
  ![HH01 Maven thật](https://github.com/user-attachments/assets/361c0a97-3b77-405e-96ad-3acd53425e53)
- HH02 [Issue #12](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/12), [PR #37](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/37).
  ![HH02 TCP hai chiều](https://github.com/user-attachments/assets/979a32b1-37e2-4c45-ad13-0113ec352a01)
  ![HH02 test tích hợp 45/45](https://github.com/user-attachments/assets/95f2aa4b-f3b8-4551-9a2b-510d0e45e762)
- HH03 [Issue #16](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/16), [PR #39](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/39).
  ![HH03 NetBeans 49/49](https://github.com/user-attachments/assets/bb7b8d9e-84b0-4599-88ee-6fbd658949bf)
- HH04 [Issue #17](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/17), [PR #45 và ảnh NetBeans 60/60](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/45).
  ![HH04 tích hợp 60/60](https://github.com/user-attachments/assets/89c7bc1e-3109-440d-a0b5-39ad71b97f21)
- HH05 [Issue #21](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/21). Ảnh NetBeans thật 60/60 và 67/67 lưu riêng: HH05-NetBeans-60PASS-20261226.png và HH05-FULL-QA-NetBeans-67PASS-20261226.png; sẽ đính PR HH05 khi mở.
  ![HH05 NetBeans 67/67](https://github.com/user-attachments/assets/698cf33a-39e0-445b-b171-60cedf23d017)
- AT04 [Ảnh kiểm thử độc lập #43](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/43#issuecomment-8074869604).

## 6. Giới hạn, hướng hoàn thiện
Các test TCP nêu trên chạy localhost, không xác nhận môi trường LAN đa máy. Đã ghép AT04 trong nhánh tích hợp riêng; kiểm tra sự kiện thật khi tham gia/rời/mất kết nối và gửi/tải lại đạt. MT04 chưa ghép trong bản thử 60/60 HH04 trước đó. QA mới 67/67 đã kết hợp main 41774f4 (có MT04), HH04, AT04 và HH05, không push QA. Không trộn mã của người khác vào HH04 PR. Không đẩy database runtime hay dữ liệu cá nhân lên GitHub. HH05 trên main mới có 5 ca mới đã chạy; QA tích hợp thêm kiểm thử của HH04/AT04 và ca TCP thật; không đồng nhất 60/60 với 67/67. Huy cần rà nội dung và giải thích được luồng hoạt động trước khi nộp.
