# AT06 — Báo cáo cá nhân Client Core

**Sinh viên:** Nguyễn Thị Anh Thư — MSSV: 2380602195 — Lớp 23DTHE2  
**Nhóm:** 04 — Lập trình mạng máy tính — HUTECH  
**Đề tài:** Ứng dụng Chat Nhóm với Quản lý Phòng và Lịch sử Tin nhắn  
**Vai trò:** Client TCP, đăng nhập, danh sách phòng và điều phối giao diện.  
**Issue báo cáo:** [#24 – AT06](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/24)  
**Ngày tổng hợp:** 29/12/2026.

## 1. Mục tiêu và phạm vi

Client Core là phần kết nối người dùng với Server GroupChat. Module tiếp nhận thao tác trên Java Swing, gửi yêu cầu TCP, xử lý phản hồi JSON và cập nhật màn hình theo trạng thái phiên. Các yêu cầu bao gồm đăng nhập bằng nickname, danh sách phòng, tạo/tham gia/rời phòng, gửi nhận tin nhắn, tải lịch sử, cập nhật thành viên, đăng xuất và xử lý mất kết nối.

Mã nguồn Client Core được đối chiếu từ `aeb326d` của main, kết hợp kết quả AT05 đã được review và merge vào main ngày 29/12/2026 (merge commit `4bdaa20`, theo PR #49). AT01–AT04 thuộc phạm vi Client Core; ChatFrame, ChatPanel, MemberListPanel, Server, RoomManager và SQLite là các phần tích hợp do thành viên khác phụ trách. Client không truy cập trực tiếp cơ sở dữ liệu. AT06 chỉ bổ sung báo cáo, không thay đổi chức năng hay cấu hình Maven.

Môi trường: Apache NetBeans 22, JDK 22, Maven biên dịch Java release 21, Java Swing, TCP Socket và Gson 2.11.0. Đặc tả nhóm: [docs/protocol.md](../protocol.md).

## 2. Cấu trúc Client Core

| Thành phần | Trách nhiệm |
| --- | --- |
| [ClientMain.java](../../src/main/java/vn/edu/hutech/groupchat/client/ClientMain.java) | Điểm khởi chạy Client, tạo ClientController trên Swing EDT. |
| [ChatClient.java](../../src/main/java/vn/edu/hutech/groupchat/client/ChatClient.java) | Quản lý một kết nối TCP, đọc/ghi JSON UTF-8 theo dòng, hàng đợi gửi, callback nhận dữ liệu và mất kết nối. |
| [ClientController.java](../../src/main/java/vn/edu/hutech/groupchat/client/ClientController.java) | Quản lý phiên, nickname, roomId, frame, requestId đang chờ, timer và điều phối phản hồi/sự kiện. |
| [LoginFrame.java](../../src/main/java/vn/edu/hutech/groupchat/client/LoginFrame.java) | Nhập host, cổng, nickname; kiểm tra đầu vào; hiển thị trạng thái kết nối và lỗi đăng nhập. |
| [RoomListFrame.java](../../src/main/java/vn/edu/hutech/groupchat/client/RoomListFrame.java) | Hiển thị danh sách phòng, số thành viên, tạo phòng, làm mới, tham gia và đăng xuất. |
| [ClientTheme.java](../../src/main/java/vn/edu/hutech/groupchat/client/ClientTheme.java) | Thành phần giao diện dùng chung, thống nhất màu sắc, kiểu nút và ô nhập của Client. |
| [ChatFrame.java](../../src/main/java/vn/edu/hutech/groupchat/client/chat/ChatFrame.java) và các panel | Module giao diện chat được tích hợp: hiển thị tin nhắn, lịch sử, sự kiện hệ thống và thành viên. |

```mermaid
flowchart LR
    U["Người dùng"]
    subgraph Client["Java Swing Client"]
        F["LoginFrame / RoomListFrame / ChatFrame"]
        C["ClientController"]
        T["ChatClient"]
        F -->|Thao tác| C
        C -->|Cập nhật trên EDT| F
        C -->|Đưa yêu cầu vào queue| T
        T -->|Callback nhận phản hồi| C
    end
    S["ChatServer và RequestRouter"]
    R["RoomManager"]
    D[("SQLite")]
    U --> F
    T <-->|TCP + JSON UTF-8| S
    S <--> R
    R <--> D
```

## 3. Kết nối TCP và giao thức JSON (AT01)

Phương thức `ChatClient.connect(host, port, onMessage, onDisconnect)` tạo socket và thực hiện kết nối với thời gian chờ TCP 5 giây. Mỗi phiên sử dụng một đối tượng Connection chứa socket, hàng đợi FIFO giới hạn 4096 thông điệp, trạng thái ready, callback và luồng ghi. `send(WireMessage)` trả boolean theo khả năng đưa dữ liệu vào hàng đợi; không thực hiện I/O socket trực tiếp trên giao diện. `isConnected()` kiểm tra kết nối đang sẵn sàng; `close()` giải phóng kết nối chủ động.

Client và Server dùng chung hợp đồng [WireMessage](../../src/main/java/vn/edu/hutech/groupchat/common/WireMessage.java) và [Protocol](../../src/main/java/vn/edu/hutech/groupchat/common/Protocol.java). Một thông điệp gồm `type`, `requestId`, `data`. Gson mã hóa thành JSON, ghi thêm ký tự xuống dòng, flush; bên nhận dùng readLine rồi decode. requestId do Protocol.request tạo bằng UUID. Phản hồi yêu cầu dùng requestId tương ứng, sự kiện chủ động dùng requestId bằng null.

Ví dụ minh họa yêu cầu và phản hồi (requestId và dữ liệu ví dụ, không phải log kiểm thử):

```json
{"type":"LOGIN","requestId":"r1","data":{"nickname":"AnhThu"}}
{"type":"LOGIN_OK","requestId":"r1","data":{"nickname":"AnhThu"}}
```

| Yêu cầu | Phản hồi thành công | Ý nghĩa |
| --- | --- | --- |
| LOGIN | LOGIN_OK | Đăng nhập bằng nickname. |
| LIST_ROOMS | ROOM_LIST | Lấy danh sách phòng. |
| CREATE_ROOM | CREATE_OK | Tạo phòng và làm mới lobby. |
| JOIN_ROOM | JOIN_OK, HISTORY | Tham gia phòng và tải lịch sử. |
| SEND_MESSAGE | NEW_MESSAGE | Server xác nhận và phân phối tin. |
| GET_HISTORY | HISTORY | Tải lại lịch sử theo batch. |
| LIST_MEMBERS | MEMBERS | Lấy danh sách thành viên. |
| LEAVE_ROOM | LEAVE_OK | Rời phòng, quay về lobby. |

ERROR chứa code và message; Client hiển thị lỗi phù hợp. ROOM_EVENT, MEMBERS và NEW_MESSAGE có thể được gửi chủ động từ Server cho Client tùy trường hợp. Nickname là định danh phiên, không phải cơ chế xác thực bằng mật khẩu.

## 4. Luồng nền và Swing EDT

`ClientMain.main()` dùng `SwingUtilities.invokeLater()` để khởi động giao diện. Swing EDT (Event Dispatch Thread) xử lý sự kiện nút bấm và cập nhật giao diện. Để không chặn EDT bằng thao tác mạng:

- `client-connect`: luồng nền thực hiện kết nối TCP và đưa yêu cầu LOGIN vào queue.
- `client-reader`: đọc từng dòng JSON, decode và gọi callback onMessage; nhận EOF hoặc lỗi thì kết thúc kết nối.
- `client-writer`: lấy thông điệp từ queue, encode, write, flush tuần tự. Một writer cho mỗi kết nối tránh ghi chồng các dòng JSON.
- Callback về ClientController được đưa qua `SwingUtilities.invokeLater()`; các phương thức điều phối dùng `deferToEdt()` để chuyển tác vụ về EDT khi cần.
- Timer Swing theo dõi timeout đăng nhập 5 giây (sau khi gửi yêu cầu) và các yêu cầu phòng, thành viên, gửi tin 10 giây. Timeout kết nối TCP và timeout chờ LOGIN là hai giai đoạn khác nhau.

ClientController lưu map `pending` từ requestId đến loại yêu cầu, `currentRoomId`, `requestedRoomId` và các frame. Phản hồi từ kết nối đã thay thế hoặc requestId không còn hiệu lực bị bỏ qua. Khi timeout, bộ điều phối phục hồi giao diện hoặc yêu cầu đăng nhập lại nếu trạng thái Server chưa xác định. Không tạo socket mới chỉ để đổi màn hình.

Cơ chế này giúp giao diện vẫn nhận được sự kiện trong lúc chờ mạng. Đây không phải cam kết UI luôn phản hồi với mọi kích thước lịch sử hoặc mọi lỗi mạng: decode, render và xử lý queue vẫn chịu giới hạn tài nguyên.

## 5. Giao diện đăng nhập, danh sách phòng và điều phối (AT01–AT03)

### 5.1. Đăng nhập

LoginFrame chuẩn bị host mặc định 127.0.0.1, cổng 5000 và nickname. Client kiểm tra host không trống, cổng là số trong khoảng 1–65535, nickname dài 1–24 ký tự và không chứa ký tự điều khiển. Hostname/IP sai có thể phát sinh lỗi kết nối ở tầng Socket; ngày kiểm thử dùng IP không hợp lệ 256.256.256.256. Khi đang kết nối, khóa ô nhập và nút Kết nối. Chỉ khi nhận LOGIN_OK, controller đóng LoginFrame và gọi `showLobby()` để mở RoomListFrame trước, rồi gọi `refreshRooms()` gửi LIST_ROOMS. Trong khi chờ, lobby ở trạng thái bận; chỉ khi nhận ROOM_LIST hợp lệ, `handleRoomList()` cập nhật model và gọi `setBusy(false)`, cho phép thao tác với danh sách phòng đã tải xong.

### 5.2. Lobby và phòng chat

RoomListFrame dùng DefaultListModel và JList để hiển thị RoomInfo, gồm roomId, roomName, memberCount. Nút Làm mới gọi refreshRooms; Tạo phòng gọi createRoom; Server trả CREATE_OK thì tải lại danh sách. Tham gia gửi JOIN_ROOM theo roomId được chọn, chỉ mở ChatFrame sau JOIN_OK có roomId phù hợp. Client giữ cùng kết nối TCP và khóa gửi tin cho đến khi lịch sử ban đầu hoàn tất. ChatFrame do module giao diện của thành viên khác cung cấp.

```mermaid
sequenceDiagram
    actor N as Người dùng
    participant C as ClientController
    participant S as Server
    N->>C: Nhập host, port, nickname
    C->>S: TCP connect, LOGIN
    alt Đăng nhập hợp lệ
        S-->>C: LOGIN_OK
        C-->>N: Đóng LoginFrame, mở RoomListFrame
        C->>S: LIST_ROOMS
        C-->>N: Hiển thị trạng thái đang tải, khóa thao tác lobby
        S-->>C: ROOM_LIST
        C-->>N: Cập nhật danh sách phòng, bỏ trạng thái bận
        N->>C: Chọn phòng và tham gia
        C->>S: JOIN_ROOM
        S-->>C: JOIN_OK
        C-->>N: Mở ChatFrame, khóa gửi
        loop Các batch HISTORY (cùng requestId)
            S-->>C: HISTORY, batchIndex, done
        end
        C-->>N: Hiển thị đầy đủ lịch sử, bật gửi
        N->>C: Gửi tin nhắn
        C->>S: SEND_MESSAGE
        S-->>C: NEW_MESSAGE
        C-->>N: Hiển thị tin đã được Server xác nhận
        N->>C: Rời phòng
        C->>S: LEAVE_ROOM
        S-->>C: LEAVE_OK
        C-->>N: Đóng ChatFrame, mở lại RoomListFrame
        C->>S: LIST_ROOMS
        C-->>N: Hiển thị trạng thái đang tải, khóa thao tác lobby
        S-->>C: ROOM_LIST
        C-->>N: Cập nhật danh sách phòng, bỏ trạng thái bận
    else Đăng nhập lỗi
        S-->>C: ERROR
        C-->>N: Báo lỗi, cho nhập lại
    end
```

### 5.3. Tin nhắn và lịch sử

Client kiểm tra tin nhắn không trống, tối đa 1000 ký tự và đúng trạng thái trong phòng trước SEND_MESSAGE. Không tự hiển thị tin gửi ngay khi bấm nút; chờ NEW_MESSAGE từ Server. ClientController lọc roomId và gọi ChatFrame.appendMessage. ChatPanel của module giao diện tích hợp dùng seenIds để lọc trùng theo id và duy trì thứ tự bản ghi. Server lưu tin nhắn vào SQLite trước khi phân phối; Client chỉ hiển thị kết quả Server trả về.

Khi tham gia phòng, HISTORY có cùng requestId với JOIN_ROOM, batchIndex tăng từ 0 và done xác định batch cuối. Client giữ request đang chờ đến done=true; bỏ qua batch đã xử lý, kiểm tra thứ tự và roomId, gia hạn timeout khi còn batch tiếp theo. Khi LEAVE_OK hợp lệ, dispose ChatFrame, mở lobby và LIST_ROOMS trên socket hiện tại.

## 6. Sự kiện phòng, mất kết nối và cải tiến (AT04)

MEMBERS được dùng như snapshot thành viên, ROOM_EVENT chứa JOINED, LEFT hoặc DISCONNECTED. Controller kiểm tra roomId rồi chuyển cho ChatFrame; không suy luận danh sách thành viên chỉ dựa trên dòng sự kiện. Các tin nhắn và sự kiện live đến trong lúc tải HISTORY được giữ trong bufferedChatEvents để hiển thị sau khi xử lý lịch sử; snapshot MEMBERS vẫn được cập nhật theo phản hồi mới.

### 6.1. Lỗi tải lại lịch sử và bản sửa sau review

Ca review của AT04 phát hiện: khi GET_HISTORY nhận batch 0 chưa hoàn tất rồi Server trả STORAGE_ERROR, việc xóa transcript ngay ở batch 0 làm mất một phần nội dung cũ đang hiển thị. Đây là lỗi hiển thị, không phải bằng chứng mất dữ liệu SQLite.

Bản sửa `b3cdef8` bổ sung pendingReloadHistory để chỉ thay transcript khi nhận đủ các batch hợp lệ và done=true. Khi tải lại lỗi hoặc timeout, giữ transcript trước đó, bỏ snapshot chưa hoàn thành, hiển thị các tin/sự kiện live đã nhận, mở lại nút gửi và cho phép tải lại. Với JOIN_HISTORY ban đầu, nếu không nhận đủ dữ liệu thì đóng phiên và yêu cầu đăng nhập lại. Đây là điểm khác với việc xóa nội dung khi tải lại ngay ở batch đầu.

Minh chứng: [PR #43 – AT04](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/43), commit `b3cdef8` và [At04ClientEventsTest.java](../../src/test/java/vn/edu/hutech/groupchat/client/At04ClientEventsTest.java).

### 6.2. Xử lý mất kết nối và logout

Khi EOF, IOException hoặc dữ liệu không hợp lệ làm reader kết thúc, ChatClient.finish kiểm tra đúng Connection hiện tại, đưa current về null, đóng socket, ngắt writer và xóa queue. Callback mất kết nối chỉ được gửi cho kết nối kết thúc bất ngờ. Khi đóng chủ động bằng logout, không phát cảnh báo mất kết nối giả.

ClientController.closeConnection dừng timer, xóa pending, reset nickname/roomId/history và đóng ChatClient. shutdown dispose các cửa sổ đang có; logout tạo lại LoginFrame. Với mất kết nối bất ngờ, handleDisconnect gọi logout, hiển thị thông báo và cho phép người dùng đăng nhập lại bằng kết nối mới. Không có lệnh JSON LOGOUT và không tự reconnect ở nền.

## 7. Kết quả kiểm thử (AT04, AT05, AT06)

### 7.1. Kiểm thử tự động

| Phạm vi | Tests | Failures | Errors | Skipped | Kết quả |
| --- | ---: | ---: | ---: | ---: | --- |
| AT04 sau sửa review, nhánh AT04 | 56 | 0 | 0 | 0 | BUILD SUCCESS |
| AT04, riêng At04ClientEventsTest | 3 | 0 | 0 | 0 | BUILD SUCCESS |
| Mã nguồn nền AT05, aeb326d | 72 | 0 | 0 | 0 | BUILD SUCCESS |
| AT05 sau thêm hai test Client | 74 | 0 | 0 | 0 | BUILD SUCCESS |
| AT05 — reviewer TThuw kiểm thử độc lập | 74 | 0 | 0 | 0 | BUILD SUCCESS |
| AT06 — Clean and Build trên nhánh báo cáo, 29/12/2026 | 74 | 0 | 0 | 0 | BUILD SUCCESS |

Hai ca AT05 trong At05ClientConnectionTest mô phỏng Server TCP loopback gửi NICKNAME_TAKEN hoặc không trả lời LOGIN, kiểm tra thông báo lỗi, khả năng đóng socket cũ, xử lý tác vụ EDT lúc chờ, đăng nhập lại, tải lobby và logout. Dùng cổng động; test Swing cần môi trường desktop. Không tính ca bị skip là đã pass. Bộ test chung còn có kiểm thử phía Server cho ba kết nối; minh chứng thủ công cá nhân bên dưới tập trung vào hai Client.

AT05: [PR #49](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/49), commit test `ea0c352`, commit tài liệu `567bd8b` và `44bb8a8`. Ngày 29/12/2026, reviewer TThuw đã review mã kiểm thử và kiểm thử độc lập đạt 74/74 PASS, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS. Reviewer đồng thời xác nhận phối hợp kiểm thử hai máy vật lý qua Tailscale: kết nối TCP, gửi nhận tin nhắn, lịch sử và phản hồi UI khi timeout; tài liệu [docs/testing/at05.md](../testing/at05.md) phản ánh đúng phạm vi kiểm thử, phân biệt mạng riêng ảo với LAN vật lý và chỉ cập nhật tài liệu ở commit cuối `44bb8a8` (không thay đổi mã kiểm thử Java ở commit này). PR #49 đã được TThuw Approve và merge vào main tại `4bdaa20`. Số liệu 74 test của AT05 là kết quả trên nhánh AT05 trước merge, có xác nhận độc lập của reviewer.

AT06: ngày 29/12/2026, người thực hiện chạy Clean and Build trên NetBeans tại nhánh `feature/2380602195-issue-24-client-report`, tạo từ main sau khi PR #49 được merge (`4bdaa20`). Kết quả hoàn tất lúc 15:37:14 (UTC+07:00), tổng thời gian 42.100 s: 74/74 PASS, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS. Minh chứng là ảnh Output của lần Clean and Build AT06. Đây là lần kiểm thử hồi quy riêng trên nhánh báo cáo, không dùng lại kết quả AT05 và không cộng hai lần chạy thành tổng số test.

### 7.2. Kiểm thử thực tế

| Mã | Tình huống | Kết quả ghi nhận |
| --- | --- | --- |
| TC01 | Client kết nối 127.0.0.1:5000 | PASS – đăng nhập, hiển thị lobby. |
| TC02 | Hai máy qua Tailscale | PASS — người thực hiện và reviewer xác nhận kết nối TCP, chat, lịch sử qua mạng riêng ảo Tailscale. |
| TC03 | IP trống/sai, port không phải số/ngoài phạm vi | PASS – thông báo lỗi và cho thử lại. |
| TC04 | Nickname đã được sử dụng | PASS – từ chối trùng và đăng nhập bằng tên khác. |
| TC05 | Login, tạo/join phòng, leave, logout và đăng nhập lại | PASS. |
| TC06 | Gửi nhận, tải lại lịch sử, không trùng tin | PASS. |
| TC07 | Server bị dừng đột ngột, khởi động lại | PASS – thông báo mất kết nối, về login, kết nối lại và thấy phòng cũ. |
| TC08 | Server giả lập không trả lời LOGIN, phản hồi UI | PASS — kiểm thử thủ công và hồi quy AT05; reviewer xác nhận phản hồi UI khi timeout. |

Localhost dùng hai tiến trình Client trên một máy. Ở TC07, thao tác buộc dừng đúng tiến trình Server mô phỏng mất kết nối bất ngờ; không dùng kết quả này để kết luận shutdown an toàn.

Ngày 29/12/2026, hai thiết bị Windows kết nối riêng qua Tailscale, ứng dụng dùng TCP cổng 5000. Kết quả ứng dụng được xác nhận bởi người thực hiện và reviewer TThuw qua kiểm thử phối hợp, theo nhận xét Approve trên PR #49. Tailscale là mạng riêng ảo qua Internet, không thay thế minh chứng hai máy cùng LAN vật lý; nếu tiêu chí nhóm yêu cầu LAN vật lý thì vẫn cần xác nhận hoặc chạy bổ sung.

Cách chạy lại: mở GroupChat bằng NetBeans, chọn Clean and Build hoặc `mvn clean test` trong thư mục pom.xml. Để chạy riêng AT05 trên branch chứa test: Test File trên At05ClientConnectionTest hoặc `mvn -Dtest=At05ClientConnectionTest test`. Chạy ChatServer.java trên máy Server rồi ClientMain.java ở máy Client, nhập IP và port của Server. Không mở port router công khai.

## 8. Minh chứng công việc

| Công việc | Minh chứng |
| --- | --- |
| AT01 – TCP Client và LoginFrame | [Issue #5](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/5) · [PR #30](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/30) — đã merge (`f7c72e9`); ClientMain, ChatClient, LoginFrame và ClientController. |
| AT02 – Lobby, tạo/join phòng | [Issue #10](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/10) · [PR #33](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/33) — đã merge (`cb0b101`); RoomListFrame, ClientController. |
| AT03 – Tích hợp ChatFrame | [Issue #11](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/11) · [PR #38](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/38). |
| AT04 – Logout, events và UI | [Issue #15](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/15) · [PR #43](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/43). |
| AT05 – Kiểm thử Client | [Issue #20](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/20) · [PR #49](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/49) — Approved, merged (`4bdaa20`). |
| AT06 – Báo cáo cá nhân | [Issue #24](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/24). |

### 8.1. Minh chứng giao diện và kiểm thử

Các hình ảnh minh chứng đã được cung cấp trong
các Pull Request tương ứng:

- [PR #30 – AT01: TCP Client và đăng nhập](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/30)
- [PR #33 – AT02: Danh sách phòng](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/33)
- [PR #38 – AT03: Tích hợp ClientController](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/38)
- [PR #43 – AT04: Logout, mất kết nối và giao diện Client](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/43)
- [PR #49 – AT05: Kiểm thử Client localhost/LAN](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/49)

PR #49 đã được reviewer TThuw xác nhận 74/74
PASS, kiểm thử hai máy qua Tailscale, Approve
và merge vào main.

Minh chứng kiểm thử riêng AT06: ảnh Output NetBeans ngày 29/12/2026, hoàn tất lúc 15:37:14 (UTC+07:00), Tests run: 74, Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS (42.100 s).

Báo cáo sử dụng lại các minh chứng đã có trên
Pull Request để tránh trùng lặp hình ảnh.

## 9. Khó khăn, bài học và hạn chế

- TCP là luồng byte, không bảo toàn ranh giới thông điệp: cần quy ước JSON một dòng và writer tuần tự.
- Phải xử lý I/O trên luồng nền, chuyển cập nhật giao diện về EDT, tránh treo Swing và callback cũ tác động đến phiên mới.
- Lịch sử nhiều batch và tin live có thể tới xen kẽ; cần theo dõi requestId, roomId, batchIndex và chỉ commit snapshot tải lại khi hoàn tất.
- Khi timeout tạo phòng, join, leave hoặc gửi tin, không tự giả định Server đã thực hiện hay chưa; đóng phiên và yêu cầu kiểm tra lại trong trường hợp không xác định trạng thái.
- Client dùng nickname, không có TLS, xác thực mật khẩu hay reconnect tự động. Phạm vi demo là mạng tin cậy; không phải dịch vụ chat bảo mật trên Internet.
- Kết quả thực tế tập trung vào localhost và kết nối hai máy qua Tailscale, chưa đo sức tải lớn, không được xem là bằng chứng LAN vật lý hoặc độ trễ trực tiếp giữa hai máy.

## 10. Kết luận

Phần Client Core đã thực hiện kết nối TCP, xử lý JSON, điều phối giao diện Swing, quản lý phiên và tích hợp các chức năng chat/phòng với Server. Các bản sửa sau review giúp Client phục hồi khi lỗi đăng nhập, mất kết nối và tải lại lịch sử chưa hoàn thành. Kết quả kiểm thử AT05 đạt 74/74 test, được reviewer kiểm thử độc lập và xác nhận kiểm thử thủ công hai máy qua Tailscale. PR #49 đã được Approve và merge vào main. Lần Clean and Build riêng trên nhánh AT06 ngày 29/12/2026 cũng đạt 74/74 PASS, không có failure, error hoặc skipped. Báo cáo phản ánh phạm vi đóng góp cá nhân và trạng thái PR tại thời điểm tổng hợp, không thay đổi mã nguồn của nhóm.
