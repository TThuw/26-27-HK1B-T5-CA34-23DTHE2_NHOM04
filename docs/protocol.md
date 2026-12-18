# Đặc tả kỹ thuật và giao thức truyền thông — Group Chat

**Nhóm 04 — Lập trình mạng**

Ngày thống nhất thiết kế: 17/12/2026.

Đề tài: Ứng dụng Chat Nhóm với Quản lý Phòng và Lịch sử Tin nhắn.

Repository: `26-27-HK1B-T5-CA34-23DTHE2_NHOM04`. Tài liệu mô tả thiết kế và tiêu chí nghiệm thu, không phải báo cáo kết quả triển khai.

## 0. Mục đích và nguyên tắc thiết kế
Tài liệu xác định các hợp đồng giao tiếp giữa Client, Server, module quản lý phòng và lưu trữ, bao gồm môi trường phát triển, package, API Java, thông điệp JSON, cơ sở dữ liệu và tiêu chí kiểm thử.

Public API, tên trường JSON và kiểu dữ liệu, phiên bản phụ thuộc, cấu trúc DB và phạm vi chức năng được thống nhất trong tài liệu này. Chi tiết triển khai nội bộ (thuật toán, phương thức private, bố cục Swing) có thể linh hoạt nếu vẫn tuân thủ hợp đồng. Khi phát hiện lỗi của hợp đồng, cần xem xét tác động tới các module liên quan và cập nhật đồng bộ tài liệu, code và test qua Pull Request.

## 1. Phạm vi và nền tảng
- Bắt buộc: TCP Client–Server đa luồng, đăng nhập nickname (không phải xác thực tài khoản), tạo/xem danh sách phòng, join/leave, chat đúng phòng theo thời gian thực, lưu bền và tự tải toàn bộ lịch sử khi join, danh sách thành viên, thông báo vào/rời/ngắt kết nối, xử lý lỗi và log server.
- Một client có tối đa một phòng đang hoạt động; có thể rời và tham gia phòng khác. Phòng tồn tại kể cả khi không có thành viên, sau restart vẫn còn phòng và tin nhắn; thành viên trực tuyến chỉ tồn tại trong RAM. Không xóa phòng, đổi tên phòng, chat riêng, gửi file/ảnh, mật khẩu, phân quyền, mã hóa TLS, cloud hoặc web. Dùng dữ liệu thử nghiệm trong localhost/LAN tin cậy; đây không phải ứng dụng chat bảo mật cho Internet.
- Một Maven project Java 21 (JDK 21 hoặc 22, không sử dụng tính năng riêng Java 22), Apache NetBeans, Java Swing, java.net.Socket/ServerSocket, Gson JSON theo dòng UTF-8, SQLite JDBC. Không Spring, JavaFX, MySQL, Maven multi-module, module-info.java hoặc đóng gói .jar thủ công.
- Maven groupId `vn.edu.hutech`, artifactId `groupchat`, version `1.0.0`; packaging jar. `maven.compiler.release=21`, `project.build.sourceEncoding=UTF-8`. Chuẩn Maven 3.8+ (Maven bundled của NetBeans nếu phù hợp). Các dependency được quản lý tập trung trong pom.xml.
- Pin dependency: `com.google.code.gson:gson:2.11.0`; `org.xerial:sqlite-jdbc:3.46.1.0`; `org.slf4j:slf4j-nop:1.7.36` (runtime, tránh cảnh báo binding nếu dùng SLF4J 1.7.x); `org.junit.jupiter:junit-jupiter:5.10.3` (test). Pin `org.apache.maven.plugins:maven-compiler-plugin:3.13.0`, `org.apache.maven.plugins:maven-surefire-plugin:3.2.5`. Không tự thêm thư viện.
- Build chung: `mvn clean test`, `mvn clean package` (nếu không có mvn trong PATH thì chạy Maven goals trong NetBeans); không commit target/ hay jar. Run File class server.ChatServer và client.ClientMain trong NetBeans (tên package đầy đủ ở dưới). Server mặc định bind 0.0.0.0:5000, client mặc định host 127.0.0.1, port 5000. Server nhận tham số args[0] là port nếu có; LAN nhập IP máy server, không mở cổng router; nếu Windows Firewall hỏi, chỉ cho phép mạng riêng tin cậy.
- File dữ liệu tại working directory của Server: `data/groupchat.db`; tạo folder tự động. Log bằng java.util.logging ra console gồm kết nối, đăng nhập, join/leave, ngắt kết nối và lỗi; không ghi nội dung tin nhắn/token. .gitignore có target/, build/, dist/, bin/, *.class, *.jar, *.zip, nbproject/private/, .idea/, .vscode/, data/, *.db*, *.sqlite*, *.log. Không ignore source, pom.xml hoặc .form nếu có. Không commit token, email riêng tư hoặc lịch sử chat thật.

## 2. Kiến trúc và cấu trúc mã nguồn
Gốc package là `vn.edu.hutech.groupchat` (mọi đường dẫn dưới đây bắt đầu tại src/main/java/vn/edu/hutech/groupchat/). Mỗi public class/record/interface một file .java đúng tên; test cùng package dưới src/test/java. Các module có ranh giới trách nhiệm rõ ràng.

| Module | File/class chính |
| --- | --- |
| common/ | WireMessage, Protocol, RoomInfo, ChatMessage |
| server/ (không gồm room/ và storage/) | ChatServer, ClientHandler, ClientSession, UserManager, RequestRouter |
| server/room/ | ChatRoom, RoomManager, MessageDispatcher |
| client/ (không gồm chat/) | ClientMain, ChatClient, ClientController, LoginFrame, RoomListFrame |
| server/storage/ | RoomRepository, MessageRepository, SqliteStore |
| client/chat/ | ChatFrame, ChatPanel, MemberListPanel |

Các module nằm trong một Maven project. Luồng xử lý chính:

```text
[Client]  LoginFrame / RoomListFrame / ChatFrame
                           ↕
                    ClientController
                           ↕
                        ChatClient
                           ↕ TCP / JSON UTF-8
[Server]               ClientHandler
                           ↕
                      RequestRouter
                           ↕
                        RoomManager
                           ↕
                        SqliteStore
                           ↕
                          SQLite
```

ClientController điều phối LoginFrame, RoomListFrame và ChatFrame; giao diện không tạo Socket trực tiếp. ChatServer tiếp nhận kết nối và tạo ClientHandler. Server Core quản lý kết nối và phiên người dùng, RoomManager quản lý nghiệp vụ phòng, SqliteStore quản lý lưu trữ. DTO và Protocol thuộc package common, dùng chung cho Client và Server.

Bước khởi tạo project tạo các record, interface và khung class với đúng chữ ký công khai. Các phần chưa triển khai báo trạng thái phù hợp, chưa được nghiệm thu như chức năng hoàn chỉnh. Mock và stub phục vụ kiểm thử độc lập chỉ đặt trong src/test/java, không thay thế source production.

## 3. Kiểu dữ liệu và API chung (Java)
Mọi tên và kiểu dữ liệu trong phần này là bắt buộc; phần thân hàm mỗi thành viên tự triển khai. Record dùng accessor tên trường (ví dụ roomId(), không tạo thêm getRoomId() cho record). Import Gson JsonObject và java.util.List ở nơi dùng, không đổi long thành String/int.

```java
// package vn.edu.hutech.groupchat.common;
public record WireMessage(String type, String requestId, com.google.gson.JsonObject data) {}
public record RoomInfo(long roomId, String roomName, int memberCount) {}
public record ChatMessage(long id, long roomId, String sender,
                          String content, String timestamp) {}
```

Protocol (common/Protocol.java) là utility class, cung cấp:
```java
public static final Gson GSON; // GsonBuilder.serializeNulls()
public static WireMessage request(String type, JsonObject data);
public static WireMessage response(String type, String requestId, JsonObject data);
public static WireMessage event(String type, JsonObject data);
public static WireMessage error(String requestId, String code, String message);
public static String encode(WireMessage message);
public static WireMessage decode(String line);
```
GSON được khởi tạo duy nhất (không viết các dấu ; trên thành phương thức không có thân trong class thật). request sinh UUID mới; response dùng đúng requestId; event có requestId null. encode trả JSON KHÔNG có ký tự xuống dòng kết thúc; reader/writer lo phân khung. decode kiểm tra object, type là string không rỗng, requestId string không rỗng hoặc null, data là JSON object; gói sai ném IllegalArgumentException. Server kiểm tra requestId bắt buộc đối với mọi request từ client; Gson serializes null để envelope luôn có 3 trường. Mỗi request dùng id mới, không tự retry gửi tin nhắn.

## 4. Giao thức TCP (nguồn chuẩn giữa Client và Server)
Mỗi TCP connection có reader và writer, dùng BufferedReader/InputStreamReader và BufferedWriter/OutputStreamWriter với StandardCharsets.UTF_8. Mỗi JSON được gửi trên một dòng: write(encode(msg)); write("\n"); flush(). Không dùng ObjectInputStream, DataInputStream.writeUTF, Java serialization, HTTP, hoặc trộn lệnh chuỗi và JSON. Không dùng pretty-print JSON. TCP là byte stream, readLine() mới xác định biên thông điệp; newline trong content được JSON escape. Server từ chối gói request quá 16.384 ký tự Java (đọc có giới hạn hoặc kiểm tra sau readLine trong demo LAN); không dùng chung writer giữa các socket.

Envelope (type chữ hoa, requestId là UUID string cho request và response, null cho event không gắn request, data luôn là object):
```json
{"type":"LOGIN","requestId":"r1","data":{"nickname":"Alice"}}
{"type":"LOGIN_OK","requestId":"r1","data":{"nickname":"Alice"}}
{"type":"NEW_MESSAGE","requestId":null,"data":{"id":42,"roomId":1,"sender":"Bob","content":"Xin chào!","timestamp":"2026-12-23T12:00:00Z"}}
```
r1, r2… trong ví dụ là ký hiệu minh họa, code thực dùng UUID. Tên trường phân biệt hoa/thường. Dữ liệu số long/int là JSON number nguyên; timestamp là UTC ISO-8601 từ Instant.now().toString() phía server; client đổi hiển thị giờ địa phương. Không dùng alias, không đổi tên type.

### 4.1 Request → response (đúng data fields)
| Request | data request | Response thành công; data |
| --- | --- | --- |
| LOGIN | {"nickname":"Alice"} | LOGIN_OK; {"nickname":"Alice"} |
| LIST_ROOMS | {} | ROOM_LIST; {"rooms":[RoomInfo,...]} |
| CREATE_ROOM | {"roomName":"Java"} | CREATE_OK; RoomInfo |
| JOIN_ROOM | {"roomId":1} | JOIN_OK; {"roomId":1,"roomName":"Java","members":["Alice","Bob"]}, sau đó HISTORY theo mô tả 4.2 |
| LEAVE_ROOM | {"roomId":1} | LEAVE_OK; {"roomId":1} |
| SEND_MESSAGE | {"roomId":1,"content":"Hello"} | NEW_MESSAGE; ChatMessage (người gửi có cùng requestId; các người nhận khác null) |
| GET_HISTORY | {"roomId":1} | HISTORY; {"roomId":1,"batchIndex":0,"done":true,"messages":[ChatMessage,...]} |
| LIST_MEMBERS | {"roomId":1} | MEMBERS; {"roomId":1,"members":["Alice","Bob"]} |

RoomInfo JSON = {"roomId":1,"roomName":"Java","memberCount":2}. ChatMessage JSON = {"id":42,"roomId":1,"sender":"Alice","content":"Hello","timestamp":"2026-12-23T12:00:00Z"}. Mảng rỗng dùng [] chứ không dùng null. Member list gồm nickname (string) sắp xếp theo tên, không chứa sessionId.

### 4.2 Thứ tự, history và sự kiện
- LOGIN chỉ để đăng nhập phiên; chưa LOGIN_OK không thực hiện request khác. Nickname trim, 1–24 ký tự Java String.length(), không ký tự điều khiển; duy nhất không phân biệt hoa thường theo Locale.ROOT trong các phiên đang online. Server lấy sender từ phiên, không tin sender/timestamp do client cung cấp.
- Tên phòng trim, 1–50 ký tự, không ký tự điều khiển, duy nhất không phân biệt hoa thường (Locale.ROOT). CREATE_ROOM chỉ tạo phòng, KHÔNG tự join. Server cấp roomId dương từ SQLite; client làm mới LIST_ROOMS sau CREATE_OK. Khi vào hoặc quay lại lobby, Refresh gọi LIST_ROOMS. Phòng không tự xóa khi rỗng.
- JOIN_ROOM chỉ khi không ở phòng nào; nếu đang ở phòng, phải LEAVE_ROOM trước. RoomManager xử lý join dưới cùng khóa phòng/manager: kiểm tra và tải snapshot lịch sử từ DB, thêm thành viên, enqueue JOIN_OK, tiếp đó enqueue toàn bộ HISTORY (tăng id), rồi mới cho tin live cùng phòng được enqueue tiếp. Nếu lỗi đọc lịch sử trước join thì giữ nguyên trạng thái và trả ERROR. HISTORY dùng requestId của JOIN_ROOM; bắt đầu batchIndex=0, tối đa 100 tin/batch, batch cuối done=true (không lịch sử: 1 batch rỗng done=true). GET_HISTORY cũng dùng quy tắc batch này, chỉ cho thành viên đang ở phòng tương ứng.
- Khi một thành viên join, các thành viên cũ nhận ROOM_EVENT và MEMBERS mới (requestId=null). Khi leave, người rời nhận LEAVE_OK; những người còn lại nhận ROOM_EVENT và MEMBERS cập nhật. Khi disconnect, người mất kết nối không nhận LEAVE_OK; người còn lại nhận ROOM_EVENT với event=DISCONNECTED và MEMBERS. Một socket không nhận sự kiện của phòng chưa tham gia hay đã rời.
- ROOM_EVENT data = {"roomId":1,"event":"JOINED","nickname":"Alice"}; các giá trị event chỉ JOINED, LEFT, DISCONNECTED. MEMBERS có cùng payload như response LIST_MEMBERS và requestId=null khi server chủ động gửi. Thành viên không cần nhận event JOINED của chính mình vì JOIN_OK đã chứa danh sách.
- SEND_MESSAGE: kiểm tra đúng roomId đang tham gia, content không trắng, tối đa 1.000 ký tự Java; lưu thành công SQLite trước rồi mới broadcast đúng phòng (kể cả người gửi), cùng id/timestamp; sender có requestId gốc và các client khác requestId=null. Không thêm tin lạc quan ở client; chỉ hiển thị NEW_MESSAGE từ server đúng một lần. Lỗi lưu không broadcast. Không gửi NEW_MESSAGE đến lobby hoặc phòng khác.
- Client tạo ChatFrame sau JOIN_OK trên EDT; HISTORY batch 0 xóa danh sách cũ/seenIds; append theo id, chỉ mở nút gửi khi done=true. GET_HISTORY thủ công tạm khóa gửi tới done; nếu HISTORY lỗi, báo lỗi và cho gửi lại khi đang ở phòng hợp lệ. ChatFrame khử trùng id bằng Set<Long>, lọc roomId đang hoạt động; model giao diện nhận event tuần tự. Khi LEAVE_OK, đóng chat, mở lobby và LIST_ROOMS; không mở thêm socket.
- "Đăng xuất" trên UI đóng kết nối TCP (không có type LOGOUT); server cleanup ở finally/EOF. Mất kết nối đột ngột cũng cleanup giống vậy. Dùng kết nối mới và đăng nhập lại nếu cần; không tự reconnect.

### 4.3 ERROR
Dữ liệu lỗi: {"code":"ROOM_NOT_FOUND","message":"Phòng không tồn tại"}; type ERROR, requestId gốc nếu hợp lệ, nếu gói không đọc được thì null. Chỉ dùng mã sau:
BAD_REQUEST (JSON/trường sai hoặc lệnh không biết); NOT_LOGGED_IN; ALREADY_LOGGED_IN; INVALID_NICKNAME; NICKNAME_TAKEN; INVALID_ROOM_NAME; ROOM_NAME_TAKEN; ROOM_NOT_FOUND; ALREADY_IN_ROOM; NOT_IN_ROOM (chưa ở phòng hoặc roomId không trùng); INVALID_CONTENT; STORAGE_ERROR; SERVER_ERROR.
Ví dụ: {"type":"ERROR","requestId":"r2","data":{"code":"NICKNAME_TAKEN","message":"Tên đang được sử dụng"}}
Lỗi hợp lệ không làm sập server; client hiển thị message tiếng Việt, giữ màn hình/trạng thái cũ (không chuyển màn hình khi lỗi). EOF/socket error là sự kiện kết nối local, không phải JSON ERROR. Nếu request sai nghiêm trọng/line quá dài, server trả ERROR nếu còn gửi được rồi đóng socket; không treo vòng đọc.

## 5. API Server Core
```java
// package vn.edu.hutech.groupchat.server;
public interface ClientSession {
    String sessionId();
    String nickname();
    boolean send(WireMessage message);
}
```
- ChatServer: public static void main(String[] args). Khởi tạo SqliteStore(Path.of("data/groupchat.db")), store.initialize(), RoomManager(store, store), roomManager.initialize(); nếu DB lỗi thì log và dừng server, không chạy chế độ mất dữ liệu. Bind port, accept socket và xử lý nhiều ClientHandler độc lập.
- ClientHandler implements Runnable, ClientSession. sessionId UUID, nickname null trước login. Mỗi phiên một luồng đọc + một luồng ghi (FIFO queue, ví dụ LinkedBlockingQueue giới hạn 4096); send chỉ enqueue không chặn, trả false nếu đóng/quá tải, đóng socket để reader thoát khi queue đầy; writer độc quyền encode/write/newline/flush. Không chặn room lock bằng socket I/O. Một lần cleanup trong finally: RoomManager.disconnect(session), UserManager remove đúng phiên, đóng socket/reader/writer, kết thúc hai luồng. Không gọi RoomManager.disconnect từ send/writer; reader finally làm việc đó. Không log chat content.
- UserManager quản lý nickname case-insensitive bằng ConcurrentHashMap/putIfAbsent; kiểm tra tên và chỉ gán nickname khi register thành công. Xóa bằng key và đúng session, không xóa nhầm người mới đăng nhập.
- RequestRouter kiểm tra envelope, requestId, LOGIN và trạng thái đăng nhập; LOGIN_OK/ERROR do Core gửi; chuyển cả request room hợp lệ đã login sang RoomManager.handle(session, message). Không xử lý DB/room trong router, không tạo socket mới trong RoomManager.
- Server Core có thể bổ sung private method/class trong phạm vi module (không sửa thuộc room/storage). Test bằng 3 client thử hoặc JUnit fake session; cổng runtime tránh xung đột khi test.

## 6. API quản lý phòng
```java
// package vn.edu.hutech.groupchat.server.room;
public RoomManager(RoomRepository rooms, MessageRepository messages);
public void initialize() throws SQLException;
public void handle(ClientSession session, WireMessage request);
public void disconnect(ClientSession session);
```
- Chữ ký là các public member của class RoomManager, không phải các hàm rời. ChatRoom giữ roomId, roomName và các ClientSession theo sessionId. RoomManager sở hữu map phòng theo Long và map sessionId → roomId; khởi tạo từ rooms.loadRooms(), memberCount=0. MessageDispatcher là helper enqueue broadcast trong cùng package, không trực tiếp ghi socket. Không tạo Class Room/Message khác.
- RoomManager dùng synchronized cho initialize/handle/disconnect (một khóa chung cho demo nhỏ, dễ kiểm soát thứ tự); mọi mutation, đọc DB đủ để snapshot và enqueue đúng thứ tự trong khóa. Không giữ khóa qua socket I/O; ClientSession.send không chặn. Các thao tác trả response/error qua session.send(); handle xử lý SQLException thành STORAGE_ERROR, không phát sự kiện hoặc giữ thay đổi bộ nhớ chưa được lưu thành công. Core đã xác nhận login; phòng vẫn kiểm tra membership cho SEND_MESSAGE, LEAVE_ROOM, GET_HISTORY, LIST_MEMBERS.
- CREATE_ROOM dùng repository rồi cập nhật RAM; không tự đặt id. JOIN_ROOM snapshot lịch sử trước khi thay đổi member, theo phần 4.2. SEND_MESSAGE gọi messageRepository.saveMessage, rồi fanout cùng ChatMessage; gửi cho người gửi requestId gốc. Disconnect phải idempotent; xóa session khỏi room và fanout thông báo, không xóa room/DB.
- Không phụ trách code SQLite hoặc GUI. Test RoomManager qua FakeClientSession và fake repository trong src/test/java, sau đó ghép repository thật. RoomManager.handle hỗ trợ đủ 7 lệnh room ở bảng 4.1, còn LOGIN do Core.

## 7. SQLite và API lưu trữ
```java
// package vn.edu.hutech.groupchat.server.storage;
public interface RoomRepository {
    List<RoomInfo> loadRooms() throws SQLException;
    RoomInfo createRoom(String roomName) throws SQLException;
}
public interface MessageRepository {
    ChatMessage saveMessage(long roomId, String sender,
                            String content, String timestamp) throws SQLException;
    List<ChatMessage> loadHistory(long roomId) throws SQLException;
}
// SqliteStore implements RoomRepository, MessageRepository:
public SqliteStore(Path dbPath);
public void initialize() throws SQLException;
```
SqliteStore nhận path từ Core, tạo parent folder, khởi tạo schema nếu chưa có; chuyển lỗi tạo đường dẫn thành SQLException (hoặc xử lý nhất quán theo chữ ký). Mỗi operation sử dụng connection riêng/try-with-resources, bật PRAGMA foreign_keys=ON và busy_timeout=5000 mỗi connection; JDBC URL jdbc:sqlite:<path>. Các câu SQL có tham số dùng PreparedStatement. createRoom tính name_key = roomName.toLowerCase(Locale.ROOT), insert lấy id bằng SELECT last_insert_rowid() cùng connection, trả RoomInfo(id,name,0). saveMessage tương tự insert rồi lấy id cùng connection và trả ChatMessage; chỉ trả sau commit thành công. loadRooms order by id ASC; loadHistory WHERE room_id=? ORDER BY id ASC. Không dùng connection của Client. Có thể ghép transaction với retrieval id; rollback khi thất bại. Không lưu nickname online/member trong DB.

```sql
CREATE TABLE IF NOT EXISTS rooms (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name TEXT NOT NULL,
  name_key TEXT NOT NULL UNIQUE
);
CREATE TABLE IF NOT EXISTS messages (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  room_id INTEGER NOT NULL REFERENCES rooms(id),
  sender TEXT NOT NULL,
  content TEXT NOT NULL,
  sent_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_messages_room_id
  ON messages(room_id, id);
```
DB column sent_at ↔ ChatMessage.timestamp; room_id ↔ roomId, name ↔ roomName. Test với file DB tạm (JUnit @TempDir), có 2 phòng, Unicode, restart store trên cùng file, order id, không lấy nhầm history. Không đưa file DB demo lên Git.

## 8. API Client Core và giao diện
```java
// package vn.edu.hutech.groupchat.client;
// ChatClient implements AutoCloseable:
public void connect(String host, int port,
                    Consumer<WireMessage> onMessage,
                    Consumer<String> onDisconnect) throws IOException;
public boolean send(WireMessage message);
public boolean isConnected();
public void close();
// ClientController:
public ClientController();
public void start();
public void connectAndLogin(String host, int port, String nickname);
public void refreshRooms();
public void createRoom(String roomName);
public void joinRoom(long roomId);
public void leaveRoom();
public void sendChat(String content);
public void requestHistory();
public void requestMembers();
public void logout();
```
- ClientMain.main(String[] args) gọi SwingUtilities.invokeLater(() -> new ClientController().start()). ChatClient quản lý duy nhất một socket; connect chạy worker, timeout connect 5 giây; reader/writer luồng nền; send enqueue không block EDT, false nếu đóng hoặc lỗi; callback onMessage theo thứ tự reader, onDisconnect một lần khi mất kết nối bất ngờ; close idempotent, không phát callback khi chủ động logout. Không tự reconnect.
- ClientController sở hữu ChatClient, nickname và roomId hiện tại, các frame, pending requestId (nếu cần map loại request), xử lý message bằng SwingUtilities.invokeLater theo thứ tự, không block EDT. Không tạo thêm socket khi chuyển frame. Dùng Protocol.request; kiểm tra trạng thái trước khi gửi. Chỉ chuyển màn hình sau LOGIN_OK/JOIN_OK/LEAVE_OK. Khi CREATE_OK, refreshRooms; khi ERROR hiển thị thông báo, khôi phục nút; khi socket close bất ngờ dispose frame, về login.
- LoginFrame(ClientController controller); phương thức public void setBusy(boolean busy), public void showError(String message). Giao diện IP, port, nickname, nút Kết nối; validate port 1–65535.
- RoomListFrame(ClientController controller, String nickname); public void setRooms(List<RoomInfo> rooms), public void showError(String message). Giao diện lobby hiển thị roomName, memberCount; nút tạo phòng, làm mới, tham gia theo roomId, đăng xuất. Disable join khi chưa chọn; không tự join khi tạo phòng.
- ClientController tạo ChatFrame theo constructor ở mục 9. JOIN_OK gọi replaceMembers; HISTORY batch 0 gọi beginHistory rồi appendMessage; done=true bật gửi; NEW_MESSAGE appendMessage; MEMBERS replaceMembers; ROOM_EVENT appendSystemEvent. Lọc roomId, xử lý ERROR; frame không đọc JSON, chỉ nhận model từ controller. Controller tạm khóa gửi khi requestHistory, khôi phục sau done hoặc ERROR. Thời gian chạy và dispose UI trên EDT.
- Test ChatClient bằng ServerSocket giả lập gửi JSON mẫu theo hợp đồng; giao diện không treo khi IP sai/server tắt. Không sửa package server hoặc client/chat.

## 9. API giao diện chat
```java
// package vn.edu.hutech.groupchat.client.chat;
// ChatFrame extends JFrame:
public ChatFrame(ClientController controller, long roomId,
                 String roomName, String nickname);
public void beginHistory();
public void appendMessage(ChatMessage message);
public void replaceMembers(List<String> members);
public void appendSystemEvent(String event, String nickname);
public void showError(String message);
public void setInputEnabled(boolean enabled);
```
- ChatFrame bố cục đơn giản: tiêu đề phòng + nickname, ChatPanel (JTextArea read-only hoặc JList có scroll), nhập nội dung + nút Gửi, MemberListPanel (JList thành viên), nút Rời phòng và Tải lại lịch sử. Sử dụng Swing thuần, tự code layout; bố cục đồng nhất Login/Lobby/Chat (font Dialog, nút rõ, dùng system Look & Feel mặc định); không dùng .form trùng hoặc giao diện web.
- ChatPanel giữ Set<Long> seenIds; beginHistory xóa nội dung và seenIds; appendMessage bỏ qua trùng id hoặc sai roomId; hiển thị sender/timestamp (HH:mm:ss, ngày nếu cần)/content. appendSystemEvent hiển thị trạng thái dễ hiểu, không ghi DB. MemberListPanel update từ list đầy đủ; không tự thêm/xóa theo suy đoán.
- Nút Gửi gọi controller.sendChat(content), không tự append; nút Rời gọi controller.leaveRoom(); nút Tải lại gọi controller.requestHistory(); nút đóng cửa sổ gọi controller.logout() (không EXIT_ON_CLOSE làm mất cleanup). ChatFrame không quản lý ChatClient/socket/DB; chỉ controller kết nối. setInputEnabled(false) khi chưa tải history xong.
- Tất cả phương thức UI được gọi trên EDT. Kiểm thử giao diện độc lập bằng mock controller/view khi module mạng chưa hoàn thành; kiểm thử thực tế sau tích hợp. Giao diện không thay đổi hợp đồng ClientController/ChatClient hoặc giao thức TCP.

## 10. Trình tự tích hợp module
1. Khởi tạo Maven project, cấu hình phụ thuộc, DTO, interface và public API; kiểm tra build khung project.
2. Triển khai và kiểm thử SQLite repository, mô hình phòng, Server TCP và cơ chế đăng nhập, transport TCP của Client.
3. Tích hợp router và chức năng tạo, liệt kê, tham gia, rời phòng. Kiểm thử lưu trữ phòng và snapshot lịch sử.
4. Tích hợp lưu tin nhắn trước khi broadcast, xử lý HISTORY đầy đủ, điều phối giao diện chat và sự kiện NEW_MESSAGE. Kiểm thử ba Client trong hai phòng.
5. Hoàn thiện tải lịch sử, danh sách thành viên, thông báo trạng thái, xử lý mất kết nối, cleanup và log.
6. Kiểm thử tích hợp qua localhost/LAN, kiểm thử restart Server và khắc phục lỗi trước khi nghiệm thu. Ghi nhận kết quả kiểm thử thực tế.

## 11. Kịch bản nghiệm thu cuối
1. Server chạy, Client A/B/C kết nối; A, B, C nickname khác nhau; kiểm tra tên trùng và IP/cổng sai không crash.
2. A tạo phòng Java, C tạo phòng Database; lobby thấy 2 room; A/B vào Java, C vào Database. Phòng trống vẫn tồn tại. A không thể join Database khi chưa leave.
3. A gửi tiếng Việt; A/B hiển thị đúng 1 bản tin cùng sender/giờ, C không nhận. C gửi thì chỉ C nhận. Gửi trắng, quá dài, roomId sai bị ERROR.
4. B rời phòng; A thấy LEFT + member list đúng. B join lại Java, tự nhận toàn bộ history đúng thứ tự (không trùng khi gửi tin mới đang tải). B tải lại history; UI không treo.
5. Tắt đột ngột B; A thấy DISCONNECTED, member list đúng, B có thể login lại cùng nickname sau cleanup. Tắt server, client báo mất kết nối và về login.
6. Restart server dùng cùng file data/groupchat.db; hai phòng và lịch sử còn nguyên, danh sách thành viên ban đầu rỗng; login/join và chat tiếp được. Thử ít nhất 2 máy cùng mạng LAN, nếu LAN lỗi ghi rõ nguyên nhân và có localhost demo dự phòng.
7. Build Java 21 bằng mvn clean test trên môi trường phát triển; kiểm tra main không chứa file runtime, token, .jar/target. Ghi nhận minh chứng kiểm thử thực tế.
8. Test thêm JSON không hợp lệ, nickname trùng khác hoa thường, phòng trùng tên, rapid join/leave, hai client gửi đồng thời, GET_HISTORY lặp lại; không lẫn phòng, không mất tin đã lưu, server không crash.

## 12. Quản lý phiên bản và tài liệu tham khảo
- Mọi thay đổi bắt đầu từ Issue; thực hiện trên nhánh riêng theo quy tắc `feature/<MSSV>-issue-<Số_Issue>-<tên-ngắn>`. Nhánh main được bảo vệ.
- Commit theo Conventional Commits (feat:, fix:, refactor:, docs:). Pull Request chỉ merge sau review, kèm mô tả thay đổi, tác động, kết quả kiểm tra và minh chứng phù hợp với nhiệm vụ.
- README.md trình bày cách build, cách chạy và bảng đóng góp thực tế. Không lưu trong Git dữ liệu runtime, thông tin xác thực hoặc lịch sử chat thật.

**Tài liệu tham khảo**

- Java Network Programming, 4th Edition — các chương 2, 3, 8, 9.
- Tài liệu Apache Maven: https://maven.apache.org/
- Tài liệu Gson: https://github.com/google/gson
- Tài liệu SQLite: https://www.sqlite.org/docs.html
- Maven Central: https://central.sonatype.com/

