# MT06 – Báo cáo cá nhân Server Core

**Đề tài:** Ứng dụng Chat Nhóm với Quản lý Phòng và Lịch sử Tin nhắn  
**Môn:** Lập trình mạng máy tính – Nhóm 04, lớp 23DTHE2  
**Sinh viên:** Đặng Minh Thư – MSSV 2380602184  
**Vai trò:** Nhóm trưởng; Server Core, giao thức, tích hợp và điều phối  
**Issue:** [#22 – MT06](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/22) · Milestone M5 – Báo cáo  
**Ngày cập nhật:** 29/12/2026 (sau hạn kế hoạch MT06 ngày 28/12/2026)  
**Mã nguồn đối chiếu:** nhánh `main`, commit `a50284a34f38bce5c9a2801d6238234967bddd60` (bản xuất sau khi tích hợp MT05).

## 1. Mục tiêu và phạm vi công việc

Nhiệm vụ Server Core là xây dựng nền tảng kết nối TCP đa luồng, chuẩn hóa giao thức trao đổi giữa Client và Server, quản lý phiên đăng nhập, điều phối yêu cầu và dọn tài nguyên khi kết nối kết thúc. Phần này tạo hợp đồng chung để các module có thể phát triển độc lập nhưng tích hợp thành một ứng dụng thống nhất. Với vai trò nhóm trưởng, tôi đồng thời phối hợp review, tích hợp, kiểm thử hồi quy và nghiệm thu nhánh `main`.

| Nhiệm vụ | Nội dung thực hiện |
| --- | --- |
| MT01A | Chốt đặc tả kỹ thuật, cấu trúc package, API và giao thức truyền thông tại `docs/protocol.md`. |
| MT01B | Khởi tạo project Maven chung, Java release 21, DTO và hợp đồng API. |
| MT02 | TCP Server đa luồng, xử lý kết nối và đăng nhập nickname. |
| MT03 | RequestRouter, xác thực phiên và kết nối với module quản lý phòng/chat. |
| MT04 | Cleanup phiên, quản lý ngắt kết nối, nhật ký, tích hợp các hành vi giao thức hoàn chỉnh. |
| MT05 | Kiểm thử tích hợp thực tế, phối hợp AT05, khắc phục lỗi kiểm thử HH05, chốt phiên bản main. |
| MT06 | Báo cáo kỹ thuật cá nhân và tổng hợp minh chứng. |

Phần nghiệp vụ phòng/broadcast là module của Nguyễn Nhật Huy; Client Core và điều phối UI do Nguyễn Thị Anh Thư phụ trách; SQLite, lịch sử và giao diện chat là module của Nguyễn Hoàng Huy. Báo cáo chỉ mô tả các module này tại điểm giao tiếp với Server Core để giải thích kiến trúc và kiểm thử tích hợp, không coi đó là phần lập trình cá nhân của tôi.

## 2. Kiến trúc Client–Server

### 2.1. Tổng quan

Ứng dụng sử dụng một Maven project và hai điểm khởi chạy: `server.ChatServer` và `client.ClientMain`. Server mặc định lắng nghe TCP port 5000 trên địa chỉ `0.0.0.0`; mỗi Client mở một Socket đến IP/hostname của Server và cổng tương ứng. Client có thể chạy trên cùng máy qua `127.0.0.1` hoặc máy khác nếu mạng và quyền truy cập cho phép. Toàn bộ dữ liệu phòng, danh sách thành viên online và tin nhắn được quản lý phía Server; Client không kết nối trực tiếp với SQLite.

`pom.xml` xác định Java release 21, mã hóa UTF-8, Gson 2.11.0 để xử lý JSON, SQLite JDBC 3.46.1.0 (lưu trữ phía Server), SLF4J NOP 1.7.36 và JUnit Jupiter 5.10.3 để kiểm thử. Môi trường thực hiện là Apache NetBeans 22 trên Windows, JDK 22 biên dịch tương thích Java 21.

```mermaid
flowchart LR
    subgraph CLIENTS["Client Java Swing"]
        A["Client A"]
        B["Client B"]
        C["Client C"]
    end
    subgraph SERVER["Server"]
        S["ChatServer: TCP accept"]
        H["ClientHandler x N"]
        R["RequestRouter"]
        U["UserManager"]
        M["RoomManager"]
        D["MessageDispatcher"]
        Q["SqliteStore"]
        S --> H
        H --> R
        R --> U
        R --> M
        M --> D
        M --> Q
        D --> Q
        M -->|"enqueue phản hồi, sự kiện"| H
    end
    DB[("data/groupchat.db")]
    A <-->|"TCP / JSON"| H
    B <-->|"TCP / JSON"| H
    C <-->|"TCP / JSON"| H
    Q --> DB
```

*Sơ đồ 1. Kiến trúc tổng thể và các điểm tích hợp của Server Core (dựng từ mã nguồn). ChatServer tiếp nhận kết nối và tạo handler; dữ liệu TCP của từng Client sau đó được xử lý qua socket thuộc handler tương ứng.*

### 2.2. Các lớp trong phạm vi Server Core

Package gốc: `vn.edu.hutech.groupchat`. Các đường dẫn mã nguồn dưới đây tính từ `src/main/java/vn/edu/hutech/groupchat/`.

| Lớp | Trách nhiệm |
| --- | --- |
| `common/WireMessage.java` | Record chứa `type`, `requestId`, `data` (JsonObject). |
| `common/Protocol.java` | Tạo request/response/event/error, mã hóa và giải mã JSON bằng Gson strict, kiểm tra cấu trúc. |
| `common/RoomInfo.java`, `ChatMessage.java` | Record truyền thông tin phòng và tin nhắn giữa các module. |
| `server/ChatServer.java` | Khởi tạo SQLite và RoomManager, bind ServerSocket, accept, phân công handler, quản lý vòng đời Server. |
| `server/ClientHandler.java` | Quản lý socket của một Client, đọc frame, điều phối xử lý, gửi thông điệp qua hàng đợi và đóng kết nối. |
| `server/ClientSession.java` | Interface gồm `sessionId()`, `nickname()`, `send(WireMessage)`; RoomManager không cần biết cách ghi socket. |
| `server/UserManager.java` | Chuẩn hóa, đăng ký, giải phóng nickname và bảo vệ danh sách phiên người dùng đồng thời. |
| `server/RequestRouter.java` | Kiểm tra requestId, LOGIN và trạng thái phiên; chuyển yêu cầu phòng hợp lệ vào RoomManager. |

Tách lớp theo trách nhiệm giúp tầng giao tiếp mạng không chứa trực tiếp nghiệp vụ lưu tin hoặc quản lý thành viên. ClientSession là điểm thay thế được trong test: module phòng có thể chạy với session giả mà không cần mở socket thật.

## 3. Giao thức truyền thông TCP và JSON

### 3.1. TCP và định khung

TCP cung cấp luồng byte đáng tin cậy, có thứ tự trong một kết nối. TCP không tự bảo toàn ranh giới thông điệp ứng dụng, vì vậy hệ thống quy ước mỗi thông điệp là một đối tượng JSON UTF-8 trên một dòng, kết thúc bằng ký tự newline. Không giả định một lần đọc socket sẽ nhận đúng một JSON. Server dùng `InputStreamReader` và `BufferedReader`, phương thức `readBoundedLine()` đọc đến LF hoặc CR (bỏ LF tiếp theo nếu có); giới hạn mỗi dòng tối đa 16.384 ký tự UTF-16 của Java, không phải 16.384 byte. Writer ghi JSON, newline và `flush()` để đẩy dữ liệu xuống stream.

Gson được cấu hình `Strictness.STRICT` và `serializeNulls()`. `Protocol.decode()` từ chối JSON rỗng, JSON không phải object, `type` không phải chuỗi, `requestId` thiếu/sai kiểu, `data` không phải object hoặc giá trị không hợp lệ. Sau giải mã, RequestRouter yêu cầu requestId không rỗng đối với request từ Client. `Protocol.request()` tạo UUID; router không kiểm tra cú pháp UUID cho mọi request mà kiểm tra sự hiện diện và không rỗng.

### 3.2. Envelope và ví dụ

| Trường | Ý nghĩa |
| --- | --- |
| `type` | Loại yêu cầu, phản hồi hoặc sự kiện. |
| `requestId` | UUID tạo từ Client để ghép response với request; sự kiện do Server chủ động gửi có giá trị `null`. |
| `data` | JSON object chứa nội dung phụ thuộc type. |

Ví dụ minh họa theo cấu trúc thực tế trong `Protocol` và `RequestRouter` (không phải bản ghi mạng được chụp lại):

```json
{"type":"LOGIN","requestId":"00000000-0000-4000-8000-000000000001","data":{"nickname":"MinhThu"}}
```

Nếu đăng nhập thành công:

```json
{"type":"LOGIN_OK","requestId":"00000000-0000-4000-8000-000000000001","data":{"nickname":"MinhThu"}}
```

Nếu nickname đã được sử dụng:

```json
{"type":"ERROR","requestId":"00000000-0000-4000-8000-000000000001","data":{"code":"NICKNAME_TAKEN","message":"Nickname đã được sử dụng"}}
```

### 3.3. Định tuyến yêu cầu

| Request | Phản hồi hoặc sự kiện chính | Xử lý |
| --- | --- | --- |
| `LOGIN` | `LOGIN_OK` / `ERROR` | RequestRouter + UserManager |
| `LIST_ROOMS` | `ROOM_LIST` | RoomManager |
| `CREATE_ROOM` | `CREATE_OK` | RoomManager + RoomRepository |
| `JOIN_ROOM` | `JOIN_OK`, `HISTORY`; thông báo `ROOM_EVENT`, `MEMBERS` tới thành viên khác | RoomManager |
| `LEAVE_ROOM` | `LEAVE_OK`; `ROOM_EVENT`, `MEMBERS` | RoomManager |
| `SEND_MESSAGE` | `NEW_MESSAGE` | RoomManager + MessageDispatcher + MessageRepository |
| `GET_HISTORY` | Một hoặc nhiều batch `HISTORY` | RoomManager + MessageRepository |
| `LIST_MEMBERS` | `MEMBERS` | RoomManager |

`RequestRouter.handle()` kiểm tra requestId trước, xử lý LOGIN riêng, từ chối loại lệnh ngoài tập ROOM_REQUESTS bằng BAD_REQUEST và kiểm tra nickname trước khi chuyển yêu cầu hợp lệ đến `roomManager.handle()`. Mọi biến đổi nghiệp vụ phòng chỉ thực hiện tại RoomManager. Ngoài lỗi giao thức, các lỗi như NOT_LOGGED_IN, ALREADY_LOGGED_IN, INVALID_NICKNAME, NICKNAME_TAKEN, NOT_IN_ROOM, STORAGE_ERROR được trả dưới dạng ERROR. Với JSON sai hoặc frame quá dài mà không thể tin cậy requestId, handler cố gắng trả BAD_REQUEST có requestId=null rồi đóng socket lỗi. Với yêu cầu hợp lệ về cấu trúc nhưng sai nghiệp vụ, Server trả lỗi và thông thường duy trì kết nối để Client tiếp tục sử dụng.

## 4. Xử lý đa luồng và đồng bộ

### 4.1. Mô hình luồng

`ChatServer.serve()` giữ vòng lặp `serverSocket.accept()`. Với mỗi socket mới, Server tạo ClientHandler, thêm vào `activeClients`, rồi giao `handler.run()` cho `ExecutorService` tạo bởi `Executors.newCachedThreadPool()`. Luồng lắng nghe không trực tiếp đọc dữ liệu của Client. Trong mỗi handler, luồng thực thi đọc và xử lý request theo thứ tự; một luồng daemon riêng tên `server-writer-<sessionId>` chịu trách nhiệm ghi phản hồi/sự kiện.

```mermaid
flowchart LR
    S["Accept loop"] --> E["CachedThreadPool"]
    E --> R1["Reader A / ClientHandler"]
    E --> R2["Reader B / ClientHandler"]
    R1 --> P["RequestRouter"]
    R2 --> P
    P --> M["RoomManager / UserManager"]
    M --> Q1["Queue A: FIFO"]
    M --> Q2["Queue B: FIFO"]
    Q1 --> W1["Writer A"]
    Q2 --> W2["Writer B"]
    W1 --> A["Socket A"]
    W2 --> B["Socket B"]
```

*Sơ đồ 2. Luồng xử lý và hàng đợi gửi riêng của từng phiên. Broadcast và phản hồi được đưa vào hàng đợi của phiên nhận; chỉ writer của phiên đó ghi socket.*

Mỗi phiên có `LinkedBlockingQueue<Outbound>(4096)`. `send()` gọi `queue.offer()` không chờ hàng đợi trống, vì vậy bên xử lý yêu cầu không phải chờ trực tiếp thao tác ghi mạng. Khi queue đầy, handler đóng socket và trả false; phiên đó được cleanup. Writer dùng `queue.take()`, serialize, ghi newline và flush. Nếu nhiều request hoặc sự kiện cùng gửi tới một Client, một writer duy nhất tránh việc các JSON bị xen lẫn trên output stream. FIFO giữ thứ tự theo lúc các phần tử được enqueue vào từng queue; không suy diễn rằng mọi Client sẽ nhận vào đúng cùng một thời điểm trên mạng.

Với N kết nối hoạt động, có một luồng accept, N tác vụ reader trong pool và N writer tương ứng; không tính các luồng JVM, driver, shutdown hoặc luồng rỗi mà pool có thể quản lý.

### 4.2. Tài nguyên dùng chung và khóa

| Tài nguyên | Cơ chế | Tác dụng |
| --- | --- | --- |
| `activeClients` | `ConcurrentHashMap.newKeySet()`; khóa `synchronized(this)` ở bước accept/đăng ký và close | Thêm/xóa handler an toàn, phối hợp với việc dừng Server. |
| `users` | ConcurrentHashMap, `putIfAbsent`, `remove(key,session)` | Kiểm tra và đăng ký nickname nguyên tử; chỉ xóa nếu đúng phiên sở hữu tên. |
| `queue` | LinkedBlockingQueue có giới hạn | Nhiều bên enqueue, một writer dequeue; kiểm soát mức đệm theo số thông điệp. |
| `closing` | AtomicBoolean, `compareAndSet(false,true)` | Nhiều nhánh lỗi có thể gọi đóng socket nhưng chỉ một nhánh thực hiện thao tác đóng ban đầu. |
| `nickname`, `closed` | volatile | Bảo đảm thay đổi trạng thái được nhìn thấy giữa các luồng; không thay thế khóa cho thao tác kết hợp. |
| `RoomManager` (module Nhật Huy tích hợp) | Các thao tác quản lý phòng `synchronized` trên manager | Bảo vệ map phòng, map phiên và thứ tự xử lý lưu/broadcast, đồng bộ JOIN/HISTORY/event. |

Các thao tác đồng bộ nickname và quản lý phòng là cần thiết vì một Server phục vụ đồng thời các phiên độc lập. Chỉ dùng HashMap và kiểm tra rồi thêm bằng hai thao tác riêng lẻ có thể cho hai phiên giành cùng nickname. Tương tự, broadcast và JOIN cùng lúc có thể khiến lịch sử và tin mới không khớp nếu không có thứ tự enqueue rõ ràng. RoomManager giữ khóa khi thực hiện nghiệp vụ, bao gồm lưu/đọc DB và enqueue; việc ghi socket do writer thực hiện ngoài khóa. Khóa toàn manager đơn giản hóa tính đúng đắn trong phạm vi đồ án nhưng làm các phòng chia sẻ điểm tuần tự hóa xử lý.

## 5. Quản lý phiên đăng nhập, điều phối và ngắt kết nối

### 5.1. Đăng nhập

Khi kết nối, mỗi ClientHandler tạo một `sessionId` UUID. Ban đầu nickname chưa được đặt; một socket tồn tại không có nghĩa đã đăng nhập. Router nhận LOGIN và:

1. Từ chối nếu phiên đã đăng nhập.
2. Kiểm tra trường nickname là chuỗi. UserManager trim, giới hạn từ 1 đến 24 đơn vị ký tự Java, từ chối ký tự điều khiển.
3. Chuẩn hóa khóa bằng `toLowerCase(Locale.ROOT)`, giữ nickname hiển thị đã trim.
4. Đăng ký bằng `users.putIfAbsent(key, session)`. Hai phiên gửi cùng tên, kể cả khác hoa/thường, không đồng thời đăng ký thành công.
5. Sau khi thành công, đặt nickname cho session, enqueue LOGIN_OK giữ requestId và ghi log.

```mermaid
sequenceDiagram
    participant C as Client
    participant H as ClientHandler
    participant R as RequestRouter
    participant U as UserManager
    C->>H: LOGIN JSON với nickname
    H->>R: handle(session, request)
    R->>U: normalizeNickname + register
    alt Tên hợp lệ và chưa được dùng
        U-->>R: true
        R->>H: setNickname và send LOGIN_OK
        H-->>C: Writer gửi LOGIN_OK
    else Tên trùng
        U-->>R: false
        R->>H: send ERROR NICKNAME_TAKEN
        H-->>C: Writer gửi ERROR
    end
```

*Sơ đồ 3. Luồng đăng nhập hợp lệ hoặc trùng nickname. Yêu cầu sai kiểu, nickname không hợp lệ hoặc đăng nhập lại một phiên đã đăng nhập được xử lý bằng ERROR riêng trước nhánh đăng ký.*

Đây là cơ chế định danh nickname theo phiên, không phải xác thực bằng tài khoản/mật khẩu hay hệ thống phân quyền người dùng. Khi gửi tin, Server lấy nickname từ phiên xác thực chứ không tin trường người gửi tùy ý do Client cung cấp.

### 5.2. Tích hợp nghiệp vụ phòng và lịch sử

Server khởi tạo một SqliteStore và RoomManager dùng chung tại constructor; router dùng cùng instance cho các handler. RoomManager quản lý một phòng hoạt động cho mỗi session và kiểm tra quyền thành viên trước khi LEAVE, SEND_MESSAGE, GET_HISTORY hoặc LIST_MEMBERS. Client không quyết định tin nhắn đã được lưu hay tự xác nhận việc tham gia phòng.

Khi JOIN, RoomManager đọc lịch sử trước khi attach, sau đó enqueue JOIN_OK và các batch HISTORY (tối đa 100 tin/batch, có `batchIndex` và `done`, cả batch rỗng khi phòng chưa có tin); sau đó thông báo JOINED và snapshot MEMBERS cho các thành viên khác. Các thao tác này được tuần tự hóa bởi khóa của manager. Khi SEND_MESSAGE hợp lệ (chuỗi không rỗng trắng, tối đa 1.000 ký tự Java), MessageDispatcher gọi lưu DB trước khi enqueue NEW_MESSAGE cho đúng người trong phòng, gồm cả người gửi. Bản gửi cho người gửi giữ requestId; các người nhận khác nhận requestId=null. ID và timestamp được Server/lưu trữ tạo; khi lưu thất bại, RoomManager trả STORAGE_ERROR thay vì thông báo gửi thành công.

```mermaid
sequenceDiagram
    participant C as Client A
    participant H as Handler A
    participant R as Router
    participant M as RoomManager
    participant S as SqliteStore
    participant B as Thành viên phòng
    C->>H: SEND_MESSAGE
    H->>R: handle(session, request)
    R->>M: handle, kiểm tra quyền phòng
    M->>S: MessageDispatcher gọi repository.saveMessage
    alt Lưu thành công
        S-->>M: ChatMessage, ID sau commit
        M->>H: enqueue NEW_MESSAGE, requestId gốc
        M->>B: enqueue NEW_MESSAGE, requestId null
        H-->>C: Writer gửi JSON
    else Lưu lỗi
        S-->>M: SQLException
        M->>H: enqueue STORAGE_ERROR
        H-->>C: Writer gửi ERROR
    end
```

*Sơ đồ 4. Luồng tích hợp gửi tin qua Server Core. Hành vi lưu, broadcast thuộc module phòng và lưu trữ của các thành viên phối hợp; thông điệp của từng Client được phát qua writer riêng.*

### 5.3. Xử lý mất kết nối và giải phóng tài nguyên

Khi Client đóng kết nối, kết quả đọc EOF, xảy ra lỗi I/O (ví dụ RST) hoặc queue bị đầy, socket sẽ được đóng. `ClientHandler.run()` thực hiện cleanup trong finally: đóng socket theo cơ chế AtomicBoolean, interrupt và chờ writer kết thúc tối đa 1 giây, xóa queue, gọi `router.disconnect(this)` rồi ghi log. `RequestRouter.disconnect()` gọi `RoomManager.disconnect(session)`; nếu còn trong phòng, manager detach và gửi ROOM_EVENT(DISCONNECTED) cùng snapshot MEMBERS tới người còn lại. Dù room cleanup gặp RuntimeException, finally vẫn cố gắng giải phóng nickname đúng phiên qua UserManager. Sau khi handler.run kết thúc, `ChatServer` xóa handler khỏi activeClients bằng finally của tác vụ pool.

```mermaid
flowchart TD
    I["EOF / lỗi socket / Server đóng / queue đầy"] --> C["closeConnection: compareAndSet"]
    C --> F["Reader finally: interrupt writer, join có giới hạn"]
    F --> Q["queue.clear"]
    Q --> R["RequestRouter.disconnect"]
    R --> M["RoomManager detach nếu đang ở phòng"]
    M --> N["DISCONNECTED + MEMBERS nếu có thành viên khác"]
    N --> U["UserManager.remove đúng nickname và session"]
    U --> A["Xóa handler khỏi activeClients"]
```

*Sơ đồ 5. Cleanup khi kết nối kết thúc; bước giải phóng nickname nằm trong finally ở router ngay cả khi cleanup phòng lỗi.*

Việc đóng kết nối của một phiên không dừng vòng accept hoặc các phiên khác. Khi tắt toàn bộ Server, shutdown hook gọi `ChatServer.close()`; phương thức đánh dấu closed, đóng ServerSocket để giải phóng accept, đóng các handler đang hoạt động, gọi executor.shutdown, chờ tối đa 5 giây và nếu chưa kết thúc gọi shutdownNow rồi chờ thêm tối đa 2 giây. Server ghi cảnh báo nếu vẫn còn luồng chưa kết thúc, không khẳng định mọi shutdown cưỡng chế đều hoàn tất sạch.

Khi khởi động lại, phòng và tin nhắn được đọc từ SQLite; thành viên online và nickname là trạng thái trong bộ nhớ, không được phục hồi như phiên kết nối cũ. Client phải kết nối/đăng nhập lại. Trong Client Core tích hợp, ChatClient có connect timeout 5 giây và ClientController có timeout cho đăng nhập 5 giây, thao tác phòng 10 giây, xử lý callback UI trên Swing EDT. Server hiện chưa đặt read timeout/heartbeat ở socket, do đó lỗi đứt mạng im lặng có thể chỉ được phát hiện khi tầng TCP nhận biết hoặc khi thao tác tiếp theo thất bại; không cam kết phát hiện mọi kiểu mất mạng trong 3 giây.

### 5.4. Ghi nhật ký

Server dùng `java.util.logging.Logger` và cấu hình ConsoleHandler với UTF-8. Log ghi cổng lắng nghe, khởi tạo module, session kết nối/ngắt, LOGIN thành công, giải phóng nickname, JOIN_OK/LEAVE_OK, mã ERROR và lỗi mạng/lưu trữ. Log JOIN/LEAVE được ghi sau khi writer ghi và flush thông điệp; không coi việc flush là xác nhận Client đã hiển thị thành công. Không ghi toàn bộ nội dung tin chat hay lịch sử tại writer. SessionId và nickname cho phép đối chiếu kết nối với các sự kiện liên quan.

## 6. Kiểm thử tích hợp và nghiệm thu

### 6.1. Môi trường và cách kiểm thử

- Windows, Apache NetBeans 22, JDK 22, Maven biên dịch Java release 21.
- Kiểm thử tự động bằng JUnit; có cả test common, server, router, phòng, SQLite, Client và GUI.
- Kiểm thử TCP thực tế bằng script [MT05-TCP-Test.ps1](../testing/MT05-TCP-Test.ps1) khi Server đang chạy tại `127.0.0.1:5000`. Script tạo kết nối TCP độc lập, nickname và hai phòng riêng; không tự dừng Server hay xóa database.
- Kiểm thử Swing thủ công, restart Server và kiểm thử hai máy khác mạng qua Tailscale phối hợp AT05.
- Tài liệu chi tiết: [MT05](../testing/mt05.md), [AT05](../testing/at05.md), [NH05](../testing/nh05.md). Các bản ghi có phạm vi và phiên bản khác nhau, không cộng số ca giữa các lượt.

Để chạy lại: chọn Clean and Build trong NetBeans (hoặc Maven goal `mvn clean test` để chạy test); khởi động Server port 5000, mở PowerShell tại thư mục chứa pom.xml rồi thực hiện:

```powershell
.\docs\testing\MT05-TCP-Test.ps1
```

### 6.2. Tổng hợp kết quả có minh chứng

| Mốc / phiên bản | Kiểm thử | Kết quả thực tế |
| --- | --- | --- |
| 27/12, nền `aeb326d` | Maven ban đầu | 72/72 PASS, 0 failures, 0 errors, 0 skipped |
| 27/12, nền `aeb326d` | TCP localhost | 12/12 PASS |
| 27/12, nền `aeb326d` | GUI localhost, 3 Client / 2 phòng | 9/9 PASS |
| 27/12, nền `aeb326d` | Mất kết nối và restart | 3/3 PASS |
| 29/12, `567bd8b` | Hai máy khác mạng qua Tailscale | 7/7 PASS theo MT05; phối hợp AT05 / PR #49 |
| 29/12, `1d04f86` | Hồi quy sau khi sửa test HH05 | HH05 riêng 1/1 và Maven toàn dự án 74/74 PASS |
| 29/12, PR #48, head reviewer `536965e` | Review độc lập bởi Nguyễn Thị Anh Thư | HH05 1/1, Maven 74/74, TCP 12/12 PASS; Approve |
| 29/12, main sau merge MT05 | Clean and Build, 17:00:20 (+07:00) | 74/74 PASS, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS, 35.097 s |
| 29/12, main sau merge MT05 | Script TCP, bắt đầu 17:05:25 (+07:00), run `d9b0868f` | 12/12 PASS, localhost, phòng test 24 và 25 |
| 29/12, main sau merge MT05 | GUI, mất kết nối và restart, kiểm thử thủ công | PASS theo xác nhận của người thực hiện, không gán số ca mới chưa ghi riêng |

Kết quả 74/74 và 12/12 sau merge là các lần nghiệm thu mới trên main, không chỉ lặp lại số liệu của nhánh MT05. Hai kết quả kiểm thử hai máy và localhost được báo cáo riêng. Tailscale là VPN kết nối hai máy vật lý ở hai mạng khác nhau, không đồng nghĩa với kiểm thử hai máy cùng LAN vật lý. Chưa có minh chứng LAN vật lý cùng Wi-Fi/switch; không ghi nhận là đã thực hiện.

### 6.3. Các ca TCP trên main

| Mã | Kịch bản kiểm thử | Kết quả |
| --- | --- | --- |
| TCP01 | JSON sai và frame quá dài bị từ chối | PASS |
| TCP02 | Login, nickname trùng, requestId, lệnh lạ | PASS |
| TCP03 | Tạo/liệt kê hai phòng, trùng tên phòng | PASS |
| TCP04 | JOIN, thành viên, quyền thao tác đúng phòng | PASS |
| TCP05 | Tin rỗng/quá dài/sai kiểu và roomId sai | PASS |
| TCP06 | UTF-8, cùng ID tin nhắn, cách ly phòng | PASS |
| TCP07 | 10 tin xen kẽ, cả hai Client nhận đúng một lần cùng thứ tự ID | PASS |
| TCP08 | Ba lượt tải lịch sử mỗi Client, không trùng, lịch sử tách theo phòng | PASS |
| TCP09 | Rời/vào lại phòng, thành viên và lịch sử | PASS |
| TCP10 | TCP RST, DISCONNECTED, cập nhật thành viên và tái dùng nickname | PASS |
| TCP11 | Server vẫn hoạt động sau disconnect, giữ lịch sử ở hai phòng | PASS |
| TCP12 | Năm vòng JOIN/LEAVE nhanh, số thành viên cuối và cách ly | PASS |

### 6.4. Lỗi phát hiện và cách khắc phục trong MT05

Sau khi ghép AT05, lần Maven Clean Test lúc 15:03:04 ngày 29/12 có 1 failure thuộc `Hh05DisconnectUiTest.serverStopReturnsToLoginWithoutStaleChat` (assertion Room loaded). Lần chạy lại trước khi sửa có thể PASS, cho thấy lỗi không ổn định. Test cũ chỉ chờ lobby hiển thị trong khi LIST_ROOMS có thể còn chạy bất đồng bộ; ClientController không gửi JOIN_ROOM khi còn yêu cầu đang chờ. Khắc phục: thay điều kiện chờ để JList đã enable, chứa đúng RoomInfo/roomId trên EDT rồi mới yêu cầu JOIN. Chỉ thay đổi test, không tăng timeout, không bỏ qua assertion, không sửa src/main. Commit `1d04f86`. Ca riêng và toàn bộ Maven sau sửa PASS; reviewer kiểm thử độc lập và main cuối cũng PASS.

Reviewer PR #48 góp ý cải thiện cách kiểm soát giới hạn 3 giây của TCP10. Đây là hướng cải tiến độ chính xác của kiểm thử, không phải bằng chứng hệ thống đã đảm bảo thời gian phát hiện mọi lỗi mạng.

## 7. Hình ảnh và liên kết minh chứng

Ảnh bên dưới là các vùng được cắt từ ảnh chụp kết quả thật ngày 29/12/2026 để loại bỏ thanh tác vụ, giao diện và đường dẫn không liên quan. Nội dung kết quả được giữ nguyên; không tái tạo hoặc chỉnh sửa kết quả kiểm thử.

![Kết quả Maven: 74 tests, 0 failures, 0 errors, 0 skipped](minh-thu-evidence/mt05-main-maven-74pass.webp)

*Hình 1a. Vùng tổng hợp kết quả Maven trên main: 74/74 ca đạt.*

![Maven BUILD SUCCESS, thời gian 35,097 giây, kết thúc 17:00:20](minh-thu-evidence/mt05-main-maven-build.webp)

*Hình 1b. Vùng kết quả build của cùng ảnh chụp NetBeans với Hình 1a; BUILD SUCCESS và thời điểm hoàn tất.*

![Script MT05 TCP: ALL 12 TCP TEST CASES PASSED (12/12)](minh-thu-evidence/mt05-main-tcp-12pass.webp)

*Hình 2. PowerShell – nghiệm thu TCP localhost trên main, 12/12 PASS; output ghi rõ restart, GUI và đa máy là kiểm thử riêng.*

![Review độc lập của nguyenthu2195 đối với PR #48](minh-thu-evidence/mt05-pr48-review.webp)

*Hình 3. Reviewer kiểm thử độc lập và approve PR #48 trước khi merge.*

- [PR #48 – MT05](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/48): kết quả kiểm thử tích hợp, hình ảnh GUI, xử lý ngắt kết nối, log, review và nghiệm thu main cuối.
- [PR #49 – AT05](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/49): minh chứng phối hợp hai máy qua Tailscale và phản hồi Client.
- [PR #46 – HH05, review độc lập](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/46#pullrequestreview-6515990220): review/test độc lập 66/66 tại nhánh kiểm tra HH05 ngày thực hiện tương ứng; không đồng nhất với main cuối (74/74).

## 8. Tổng hợp Issue và Pull Request

Các Issue/PR dưới đây liên kết công việc thuộc phạm vi cá nhân, khác với PR của thành viên phối hợp. Mã MT là mã kế hoạch nội bộ; số Issue/PR lấy theo lịch sử công việc và báo cáo tích hợp đã ghi nhận. Báo cáo MT06 là Issue #22; PR MT06 sẽ có số thực tế sau khi tạo.

| Mã | Issue | Pull Request | Nội dung |
| --- | --- | --- | --- |
| MT01A | [#1](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/1) | [#27](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/27) | Đặc tả, hợp đồng giao thức |
| MT01B | [#2](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/2) | [#28](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/28) | Skeleton Maven, DTO/API |
| MT02 | [#3](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/3) | [#31](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/31) | Server TCP đa luồng, LOGIN |
| MT03 | [#7](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/7) | [#34](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/34) | Router và tích hợp phòng/chat |
| MT04 | [#13](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/13) | [#44](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/44) | Cleanup, log, tích hợp hoàn chỉnh |
| MT05 | [#18](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/18) | [#48](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/pull/48) | Kiểm thử tích hợp và nghiệm thu main |
| MT06 | [#22](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/issues/22) | Chưa tạo khi viết tài liệu | Báo cáo cá nhân Server Core |

Các PR tích hợp/kiểm thử của thành viên khác có liên quan đến MT05: NH04 #40, NH05 #41, AT04 #43, HH04 #45, HH05 #46, AT05 #49. Chúng là công việc phối hợp, không tính thành PR lập trình cá nhân Server Core.

## 9. Hạn chế và kết luận

- CachedThreadPool không giới hạn cứng số luồng; mô hình reader/writer theo kết nối phù hợp đồ án quy mô nhỏ, chưa được kiểm thử tải lớn.
- RoomManager giữ một khóa chung, bao gồm I/O SQLite và enqueue; khi dữ liệu lớn hoặc nhiều phòng truy cập đồng thời có thể trở thành nút thắt. Lịch sử được đọc toàn bộ vào bộ nhớ rồi phân batch, không phải truy vấn phân trang. Queue giới hạn 4.096 thông điệp theo số phần tử (không theo dung lượng); nếu tràn sẽ đóng phiên thay vì chờ vô hạn.
- Nickname chỉ là định danh phiên, không có tài khoản, TLS hay xác thực mạnh; không triển khai trực tiếp tới Internet công cộng như một dịch vụ thực tế. Chưa có heartbeat/timeout đọc phía Server để phát hiện nhanh mọi trường hợp mất kết nối im lặng.
- Phạm vi kiểm thử thực tế là localhost và hai máy qua Tailscale, không xác nhận LAN vật lý, thông lượng hoặc số lượng Client tối đa. TCP10 đã PASS trong ca kiểm thử ghi nhận; đề xuất tăng độ chính xác kiểm soát thời gian.
- Nền tảng Maven, giao thức TCP/JSON, quản lý phiên, đa luồng, cleanup và điều phối phòng đã được tích hợp tại main. Kết quả nghiệm thu sau MT05 cho thấy 74/74 test Maven, 12/12 TCP và các thao tác GUI/recovery thủ công được xác nhận PASS trong phạm vi đã thực hiện. Công việc Server Core đạt yêu cầu kỹ thuật theo phạm vi kiểm thử. Báo cáo MT06 cần được reviewer xác nhận trước khi merge.

**Tài liệu đối chiếu:** [Đặc tả giao thức](../protocol.md); [README](../../README.md); [pom.xml](../../pom.xml); mã nguồn tại [commit a50284a](https://github.com/TThuw/26-27-HK1B-T5-CA34-23DTHE2_NHOM04/tree/a50284a34f38bce5c9a2801d6238234967bddd60); [báo cáo kiểm thử MT05](../testing/mt05.md); [báo cáo AT05](../testing/at05.md); [báo cáo NH05](../testing/nh05.md); [báo cáo HH06](../HH06-SQLite-va-Chat-UI-Nguyen-Hoang-Huy.md).
