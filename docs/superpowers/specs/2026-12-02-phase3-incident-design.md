# Dormly Phase 3 — Thiết kế module Incident (sự cố diện rộng)

**Ngày:** 02/12/2026

**Trạng thái:** Chủ dự án đã đồng ý viết spec; **chưa duyệt nội dung**. Chưa có mã, test hay migration nào được viết. Các câu hỏi sản phẩm ở [mục 3](#3-câu-hỏi-sản-phẩm-còn-mở) đang được viết theo khuyến nghị của người soạn và được đánh dấu **GIẢ ĐỊNH**; chủ dự án có thể đổi.

**Kế hoạch triển khai:** [2026-12-02-phase3-incident.md](../plans/2026-12-02-phase3-incident.md)

**Đối chiếu frontend:** repo [TruongDuyKhang/DormlyFrontend](https://github.com/TruongDuyKhang/DormlyFrontend) tại commit `a18b5cf` (30/11/2026), chỉ đọc mã, không cài đặt, không chạy. Màn hình do một lập trình viên khác làm.

**Nguồn yêu cầu:** đề xuất "Dormly Phase 3" ngày 02/11/2026 (mục Epic 2 — incident, tiêu chí nghiệm thu, kịch bản bảo vệ) và checklist công việc `INC-01` đến `INC-08` trong cùng đề xuất. Đề xuất không nằm trong repo; nội dung cần thiết được chép lại ở [mục 2](#2-truy-vết-yêu-cầu).

## 0. Thuật ngữ

| Thuật ngữ | Nghĩa trong tài liệu này |
|---|---|
| **Incident** (sự cố) | Một sự cố điện, nước hoặc Wi-Fi ảnh hưởng nhiều phòng, được ban quản lý theo dõi bằng một đầu mối và một dòng cập nhật |
| **Ticket** | Phiếu báo hỏng do một sinh viên gửi; module đã có trong hệ thống |
| **BQL** | Ban quản lý ký túc xá, gồm hai vai trò Admin và Staff |
| **Admin / Staff / Manager / User** | Vai trò tài khoản: quản trị / nhân viên vận hành / người xem báo cáo / sinh viên (`User`, hoặc `Student` nếu hệ thống dùng tên này) |
| **Nút** (building node) | Một phần tử trong cây tòa nhà hiện có: tòa, tầng, phòng hoặc cấp khác |
| **Phân phòng** (room assignment) | Bản ghi cho biết ai ở phòng nào, từ lúc nào đến lúc nào |
| **Bản cập nhật** | Một mục trong dòng thời gian của sự cố |
| **Thông báo** (notice) | Bản ghi "bản cập nhật này đã được giao cho người này qua kênh này" |
| **In-app** | Hộp thông báo nằm trong ứng dụng, lưu ở database, người dùng đọc qua API |
| **WebSocket** | Kết nối để máy chủ báo cho trình duyệt đang mở rằng có dữ liệu mới |
| **Tải lại định kỳ** (polling) | Frontend tự gọi lại API sau một khoảng thời gian để xem có gì mới |
| **Outbox** | Hàng đợi gửi lại được: việc cần gửi được lưu vào database rồi một tiến trình nền gửi và thử lại khi lỗi |
| **Idempotency key** | Mã do client sinh cho một thao tác; gửi lại cùng mã thì máy chủ không làm lần hai |
| **expectedVersion** | Số phiên bản của sự cố mà client đang nhìn thấy; nếu đã cũ thì máy chủ từ chối ghi |
| **SLA** | Hạn phản hồi đầu tiên và hạn xử lý của ticket |
| **PR** | Pull request |
| **UAT** | Người dùng chạy thử theo kịch bản để nghiệm thu |
| **MVP** | Phiên bản nhỏ nhất đủ dùng được |
| **KPI** | Chỉ số vận hành |
| **Cohort** | Nhóm bản ghi được chọn để tính một số đo |
| **UUID**, **traceId** | Mã định danh duy nhất; mã để dò một request trong log |

## 1. Mục tiêu và giới hạn

Sinh viên đang bị mất điện, nước hoặc Wi-Fi biết BQL đã tiếp nhận chưa, ai là đầu mối, có phương án tạm thời nào, khi nào có tin tiếp theo, và không phải gửi thêm phiếu giống nhau để hỏi. BQL gom nhiều phiếu vào một sự cố, cập nhật một lần cho đúng khu vực và chứng minh được ai đã được thông báo.

### Trong phạm vi bắt buộc

- BQL tạo, cập nhật, khôi phục và hủy sự cố; chọn khu vực ảnh hưởng, người phụ trách, mức độ.
- Dòng thời gian, giờ cập nhật tiếp theo, giờ khôi phục dự kiến có thể "chưa xác định".
- Liên kết thủ công ticket vào sự cố, không gộp và không làm lộ dữ liệu riêng của từng ticket.
- Xác định người nhận theo khu vực, loại trùng, giao thông báo qua **một** kênh kiểm chứng được, ghi nhận kết quả gửi.
- API đủ để frontend dựng màn điều phối và màn sinh viên.
- Số liệu sự cố cơ bản, đối chiếu được với danh sách bản ghi.

### Ngoài phạm vi

Bản đồ trực quan; tự phát hiện sự cố; IoT; tự giảm tiền điện, nước; tích hợp nhà thầu; push và SMS; nút "tôi cũng bị"; tự gợi ý ticket bằng AI; bản nháp và duyệt nội dung nhiều cấp; sửa hoặc xóa bản cập nhật đã đăng; thay đổi module Announcement (thông báo chung) hiện có; phân quyền Staff theo tòa.

### Kết quả không chấp nhận

Người ngoài khu vực nhận tin không liên quan; một người nhận hai lần cùng một bản cập nhật; sinh viên thấy tên, nội dung hoặc ghi chú của người báo khác; hệ thống báo "đã đăng" khi thông báo chưa được lưu; khôi phục sự cố làm đóng ticket cá nhân; ép nhân viên nhập một giờ khôi phục không có cơ sở; trình bày "đã gửi" như "đã đọc"; số liệu mẫu bị coi là số đo thật.

## 2. Truy vết yêu cầu

Cột "Kiểm thử" trỏ tới mã ca kiểm thử `T..` ở [mục 13](#13-kế-hoạch-kiểm-thử-và-nghiệm-thu). Cột "PR" trỏ tới pull request `I1`–`I8`, `FE1`, `FE2` trong kế hoạch triển khai.

### 2.1. Checklist công việc INC

| Mã | Công việc | Mục spec | Kiểm thử | PR |
|---|---|---|---|---|
| INC-01 | Dữ liệu và API incident: loại, phạm vi, người phụ trách, mức độ, trạng thái | 5, 6, 10 | T01–T04 | I1 |
| INC-02 | Màn BQL tạo/cập nhật và dòng thời gian | 6, 10.3, 11 | T05, T06, T26 | I2, FE1 |
| INC-03 | Giờ cập nhật tiếp theo; cho phép chưa biết giờ khôi phục | 6.3 | T07, T08 | I2 |
| INC-04 | Liên kết thủ công ticket, giữ riêng tư | 7 | T09–T12 | I4, I5 |
| INC-05 | Màn sinh viên xem sự cố ảnh hưởng phòng mình và vẫn báo được trường hợp riêng | 7.3, 10.4, 11 | T13, T14, T26 | I5, FE2 |
| INC-06 | Người nhận theo tòa/tầng/phòng, loại trùng cha–con | 8.1, 8.2 | T15–T17 | I3 |
| INC-07 | Kênh đã kiểm chứng; ghi gửi/lỗi; thử lại không trùng | 8.3–8.6 | T18–T21 | I3, I7 |
| INC-08 | Kiểm thử người nhận, quyền xem, nội dung công khai, hành vi sau khôi phục | 9, 13 | T11–T25 | I8 |

### 2.2. Yêu cầu phạm vi của đề xuất

| Yêu cầu | Đáp ứng ở | Kiểm thử |
|---|---|---|
| Tạo sự cố với loại điện/nước/Wi-Fi, khu vực, người phụ trách, mức độ, thời điểm phát hiện, nội dung công khai | 5, 10.3 | T01 |
| Trạng thái đang xác minh → đang xử lý → đã khôi phục, có lịch sử | 6 | T05, T06 |
| Hiển thị giờ cập nhật tiếp theo; giờ khôi phục có thể chưa biết | 6.3 | T07, T08 |
| Liên kết nhiều ticket, giữ người gửi và nội dung riêng tư, không gộp phá hủy | 7 | T09–T12 |
| Sinh viên thấy sự cố ảnh hưởng phòng mình trước khi gửi thêm ticket; vẫn báo được trường hợp riêng | 7.3 | T13, T14 |
| Thông báo đúng cư dân bị ảnh hưởng, xử lý cha–con; MVP dùng in-app/WebSocket, email sau khi kiểm chứng | 8 | T15–T21 |
| Ghi đã tạo/gửi/lỗi theo kênh; "đã gửi" không phải "đã đọc" | 8.4 | T18, T19 |
| Chỉ công khai nội dung vận hành | 7.2, 9.2 | T11, T12 |

### 2.3. Tiêu chí nghiệm thu của đề xuất

| Mã | Tiêu chí | Kiểm thử |
|---|---|---|
| AC-1 | Sự cố tầng 3 tòa A đến đúng nhóm cư dân, không gửi đại trà | T15 |
| AC-2 | Nhiều ticket cùng sự cố dùng chung cập nhật; không lộ comment nội bộ hay danh tính người gửi | T11, T12 |
| AC-3 | Thử lại không tạo bản tin trùng cho cùng người nhận và cùng phiên bản cập nhật | T20 |
| AC-4 | Xem được dòng thời gian từ tiếp nhận tới khôi phục, gồm người cập nhật và thời điểm | T06 |
| AC-5 | Khôi phục sự cố không tự đóng ticket cá nhân; sinh viên vẫn phản hồi được | T14 |

### 2.4. Mục liên quan khác

| Mục của đề xuất | Đáp ứng ở |
|---|---|
| MET-05: thời gian tới bản tin đầu tiên; cập nhật đúng hẹn | 12 |
| MET-01: ghi sự kiện ngay khi xây | 5.2 |
| QA-02 (riêng tư khi liên kết), QA-03 (thử lại, gửi trùng, tác vụ lỗi) | T11, T12, T20, T21 |
| Kịch bản bảo vệ bước 2, 3, 5, 7 | T25 |

## 3. Câu hỏi sản phẩm còn mở

Mỗi câu hỏi đang được viết theo khuyến nghị (**GIẢ ĐỊNH**). Đổi quyết định sau khi đã triển khai sẽ tốn thêm công.

### Q1. Kênh thông báo bắt buộc là kênh nào?

- **Vấn đề:** đề xuất nêu in-app/WebSocket và email "sau khi kiểm chứng cấu hình". Việc gửi email thật của hệ thống chưa được ai kiểm chứng, và frontend hiện chưa có thư viện WebSocket. Ví dụ: tầng 3 mất nước, nhân viên đăng tin; cần chứng minh được từng cư dân đã được giao tin.
- **Lựa chọn:**
  - (a) In-app là kênh bắt buộc, frontend tự tải lại định kỳ; tín hiệu WebSocket và email làm thêm nếu còn thời gian. Kiểm chứng được trọn vẹn bằng test, không phụ thuộc bên ngoài, đảm bảo được không trùng. Đổi lại: sinh viên chỉ thấy khi mở ứng dụng, và **bắt buộc phải có màn hình sinh viên**.
  - (b) Email là kênh bắt buộc. Sinh viên nhận được ngoài ứng dụng, không cần màn hình mới. Đổi lại: cần tài khoản gửi thư và cấu hình thật; chỉ biết máy chủ thư đã nhận, không biết thư đã đến; không cam kết tuyệt đối được "không gửi trùng".
  - (c) Cả hai đều bắt buộc. Đầy đủ nhất, thêm khoảng 2 ngày công và rủi ro trễ hạn.
- **Khuyến nghị:** (a). **GIẢ ĐỊNH.** Nếu người làm frontend không kịp màn sinh viên trước ngày khóa tính năng thì phải chuyển sang (b).

### Q2. Ngoài cư dân trong khu vực, ai còn được nhận tin?

- **Vấn đề:** sinh viên ở tầng 2 báo mất nước tại khu giặt chung, ticket được liên kết vào sự cố "tầng 3". Hoặc khu vực bị thu hẹp từ cả tòa xuống tầng 3 sau khi đã gửi tin cho cả tòa.
- **Lựa chọn:**
  - (a) Cư dân đang ở trong khu vực tại thời điểm đăng; cộng người gửi ticket đang được liên kết; riêng tin "đã khôi phục", "mở lại", "đã hủy", "đổi khu vực" gửi thêm cho người đã từng nhận tin của sự cố này. Không ai bị bỏ lại với ấn tượng sự cố còn đang diễn ra.
  - (b) Chỉ cư dân hiện đang trong khu vực. Đơn giản hơn; người đã nhận tin trước đó không biết sự cố đã xong, người báo ở ngoài khu vực không được tin.
- **Khuyến nghị:** (a). **GIẢ ĐỊNH.**

### Q3. Một cập nhật sự cố có được tính là "phản hồi đầu tiên" của các ticket đã liên kết không?

- **Vấn đề:** 30 sinh viên báo mất nước, ticket mức trung bình phải được phản hồi trong 8 giờ. Nhân viên đăng cập nhật trên sự cố nhưng không trả lời từng ticket.
- **Lựa chọn:**
  - (a) Không tính. Quy tắc SLA của ticket giữ nguyên; số liệu trung thực. Đổi lại: ticket đã liên kết vẫn có thể bị báo quá hạn và nhân viên phải trả lời từng phiếu.
  - (b) Tính tự động. Ít việc cho nhân viên, nhưng sửa định nghĩa SLA đã có, và ticket của một vấn đề riêng bị liên kết nhầm sẽ được coi là đã phản hồi.
  - (c) Thêm hành động "trả lời hàng loạt các ticket đã liên kết" bằng một comment công khai. Trung thực và ít việc, tốn thêm khoảng 1,5 ngày công.
- **Khuyến nghị:** (a) cho đợt này, (c) sau Phase 3. **GIẢ ĐỊNH.**

### Q4. Đã bấm "đã khôi phục" nhưng sự cố tái diễn thì sao?

- **Vấn đề:** nước có lại 30 phút rồi mất tiếp.
- **Lựa chọn:**
  - (a) Cho mở lại sự cố trong 24 giờ sau khôi phục, bắt buộc nêu lý do; quá 24 giờ thì tạo sự cố mới. Giữ một dòng thời gian và các liên kết ticket.
  - (b) Không cho mở lại; luôn tạo sự cố mới. Đơn giản hơn, nhưng phải liên kết lại ticket và số liệu bị tách đôi.
- **Khuyến nghị:** (a). Mốc 24 giờ là con số do người soạn đề xuất. **GIẢ ĐỊNH.**

### Q5. Staff nào được cập nhật một sự cố?

- **Vấn đề:** người phụ trách hết ca, đến giờ hẹn cập nhật. Với ticket, Staff chỉ sửa việc được giao cho mình.
- **Lựa chọn:**
  - (a) Mọi Staff và Admin đều thao tác được mọi sự cố; "người phụ trách" là đầu mối chịu trách nhiệm, không phải khóa quyền. Không bao giờ bị kẹt; lịch sử vẫn ghi ai làm gì.
  - (b) Chỉ người phụ trách và Admin. Chặt hơn, nhất quán với ticket, nhưng dễ trễ hẹn cập nhật khi đổi ca.
- **Khuyến nghị:** (a), đúng với quy tắc "Staff vận hành" của chủ dự án. **GIẢ ĐỊNH.**

### Q6. Tạo sự cố có gửi tin ngay không?

- **Vấn đề:** chọn nhầm tòa B thay vì tòa A thì tin đã gửi không thu hồi được.
- **Lựa chọn:**
  - (a) Tạo là đăng và gửi ngay (trạng thái "đang xác minh"); trước đó màn hình bắt buộc cho xem số người sẽ nhận. Nhanh, ít trạng thái; nhầm thì hủy và gửi tin đính chính.
  - (b) Có bước bản nháp rồi mới đăng. An toàn hơn, thêm trạng thái, API, màn hình.
- **Khuyến nghị:** (a). **GIẢ ĐỊNH.**

### Q7. Quá giờ hẹn cập nhật thì hệ thống làm gì?

- **Vấn đề:** hẹn 15:00 sẽ có tin, đến 16:00 chưa có.
- **Lựa chọn:**
  - (a) Chỉ gắn cờ "quá hẹn": BQL lọc được, sinh viên thấy giờ hẹn đã qua, số liệu đúng hẹn ghi nhận trễ. Không thêm tiến trình nền.
  - (b) Thêm nhắc tự động cho người phụ trách. Ít bị quên hơn, thêm khoảng 1 ngày công.
- **Khuyến nghị:** (a). **GIẢ ĐỊNH.**

### Giả định nhỏ (sửa rẻ)

| Giả định | Giá trị chọn |
|---|---|
| Mức độ | `LOW`, `MEDIUM`, `HIGH`; chỉ để hiển thị và lọc, không đổi hành vi |
| Khu vực | Chọn một hoặc nhiều nút bất kỳ trong cây tòa nhà; muốn toàn KTX thì chọn mọi tòa. Khu vực chung chưa có nút riêng thì chọn nút cha gần nhất |
| Đầu mối sinh viên thấy | Chỉ họ tên người phụ trách, không email, không số điện thoại |
| Ticket và sự cố | Một ticket thuộc tối đa một sự cố tại một thời điểm |
| Quy mô | Tối đa khoảng 2.000 người nhận cho một bản cập nhật; cần đo khi kiểm thử |
| Mã hiển thị | `SC-000001` ("sự cố"), sinh từ sequence riêng |

## 4. Hiện trạng và hướng thiết kế

Đọc mã tại commit `0d1888e` của nhánh `main`; **không chạy ứng dụng** khi viết spec này.

| Đã có | Dùng cho sự cố thế nào |
|---|---|
| Cây tòa nhà (`BuildingNode`, quan hệ cha–con) và cách lấy toàn bộ nút con (`TicketReadService.getSubtreeNodeIds`) | Dùng lại; chuyển hàm lấy cây con sang `BuildingNodeService` vì nay hai module cùng cần |
| Phân phòng (`RoomAssignment`) và điều kiện "đang ở tại thời điểm T" (`RoomAssignmentRepository.findOccupancyAt`) | Dùng đúng điều kiện đó, thêm truy vấn cho nhiều phòng một lần |
| Ticket: `buildingNode`, lọc danh sách theo cây con (`GET /api/tickets?buildingNodeId=`) | Màn điều phối dùng để tìm ticket cần liên kết; không làm API tìm kiếm mới |
| Biên nhận lệnh ticket (`ticket_command_receipts`, không có khóa ngoại tới ticket) và cách băm nội dung yêu cầu | Dùng chung cho idempotency của sự cố, tên thao tác có tiền tố `INCIDENT_`; tách phần băm thành tiện ích chung |
| Quy tắc kiểm tra độ dài ghi chú (`TicketNoteRule`), bean `Clock` UTC, `ApiResponse`, `ExceptionFactory` | Dùng lại |
| WebSocket theo từng người (`/user/queue/notifications`) và `EmailSender` | Dùng lại |
| Outbox của ticket (`ticket_outbox_events`, `ticket_deliveries`, lịch thử lại 1, 5, 15, 60, 240 phút) | Dùng lại **cách làm** và lịch thử lại; không dùng trực tiếp bảng và dispatcher (xem dưới) |
| Announcement và `POST /api/notifications` | Không dùng: chưa chọn người nhận theo cây khu vực một cách tin cậy và không gắn với một phiên bản nội dung |

**Vì sao không dùng thẳng outbox của ticket:** mỗi sự kiện bắt buộc gắn một ticket; dispatcher chỉ chạy khi module ticket mới được bật; trạng thái và số lần thử nằm ở cấp sự kiện chứ không ở từng người nhận; cả lô được gửi trong một transaction. Ticket có vài người nhận nên chấp nhận được; sự cố có hàng trăm người nhận cần trạng thái và số lần thử **riêng cho từng người**, nếu không sẽ khó chứng minh không gửi thiếu và không gửi trùng.

### Các hướng đã cân nhắc

| Hướng | Lợi ích | Đánh đổi | Quyết định |
|---|---|---|---|
| A. Module sự cố riêng; thông báo in-app được ghi cùng transaction với bản cập nhật; email (nếu làm) xử lý theo từng người nhận | Ít bộ phận chuyển động; "đã đăng" đồng nghĩa "đã giao vào hộp in-app"; không đụng luồng ticket đang chạy | Đăng tin phải ghi vài trăm đến vài nghìn dòng trong một request | **Chọn** |
| B. Tổng quát hóa outbox ticket cho cả hai module | Một cơ chế gửi | Phải sửa bảng và dispatcher ticket đang chạy; rủi ro hồi quy sát hạn | Không chọn cho đợt này |
| C. Coi sự cố là một loại ticket hoặc announcement | Ít bảng mới | Trộn quyền riêng tư của ticket với nội dung công khai; trạng thái và người nhận khác hẳn | Không chọn |

## 5. Mô hình dữ liệu

Tên dưới đây là tên logic; người triển khai được chỉnh theo convention, không đổi ý nghĩa. Thời điểm lưu theo UTC. Thêm bảng bằng migration Flyway mới có tên theo timestamp lớn hơn phiên bản cao nhất đã áp; không dựa vào `ddl-auto`.

### 5.1. Sự cố và khu vực

**`incidents`**

| Cột | Kiểu logic | Quy tắc |
|---|---|---|
| `id` | UUID | |
| `code` | chuỗi, unique | `SC-000001` |
| `type` | `ELECTRICITY`, `WATER`, `WIFI` | bắt buộc, không đổi sau khi tạo |
| `severity` | `LOW`, `MEDIUM`, `HIGH` | bắt buộc |
| `status` | `INVESTIGATING`, `IN_PROGRESS`, `RESTORED`, `CANCELLED` | xem mục 6 |
| `title` | 5–200 ký tự | công khai |
| `workaround` | tối đa 2.000 ký tự, null | phương án tạm thời hiện hành, công khai |
| `owner_id` | user | Admin hoặc Staff đang hoạt động |
| `detected_at` | thời điểm | không ở tương lai |
| `next_update_due_at` | thời điểm, null | bắt buộc khi `INVESTIGATING`/`IN_PROGRESS`; null khi đã kết thúc |
| `estimated_restore_at` | thời điểm, null | **null nghĩa là "chưa xác định"** |
| `restored_at`, `cancelled_at` | thời điểm, null | do máy chủ ghi |
| `version` | số | tăng mỗi lần sự cố thay đổi |
| `created_by`, `created_at`, `updated_at` | | do máy chủ ghi |

**`incident_areas`**: `incident_id`, `building_node_id`; unique theo cặp. Chỉ lưu danh sách đã chuẩn hóa (mục 8.2). Lịch sử đổi khu vực nằm trong bản cập nhật.

### 5.2. Dòng thời gian

**`incident_updates`** — chỉ thêm, không sửa, không xóa. Mỗi bản cập nhật, kể cả nội bộ, làm tăng `version` của sự cố; liên kết và gỡ ticket thì không.

| Cột | Quy tắc |
|---|---|
| `id`, `incident_id` | |
| `sequence` | 1, 2, 3…; unique theo `(incident_id, sequence)`; là **phiên bản cập nhật** dùng để loại trùng thông báo |
| `kind` | `OPENED`, `PROGRESS`, `STATUS_CHANGED`, `AREA_CHANGED`, `RESTORED`, `REOPENED`, `CANCELLED`, `DETAILS_CHANGED`, `INTERNAL_NOTE` |
| `visibility` | `PUBLIC` hoặc `INTERNAL`; `DETAILS_CHANGED` và `INTERNAL_NOTE` luôn `INTERNAL` |
| `message` | 10–4.000 ký tự sau khi cắt khoảng trắng |
| `from_status`, `to_status` | khi đổi trạng thái |
| `next_update_due_at`, `estimated_restore_at`, `workaround` | ảnh chụp giá trị sau bản cập nhật |
| `area_snapshot` | danh sách ID và tên khu vực sau bản cập nhật |
| `actor_id`, `occurred_at` | do máy chủ ghi |
| `recipient_count` | số người được giao thông báo; 0 với bản nội bộ |

### 5.3. Liên kết ticket

**`incident_ticket_links`**: `id`, `incident_id`, `ticket_id`, `linked_by`, `linked_at`, `unlinked_by`, `unlinked_at`, `unlink_reason`. Unique có điều kiện trên `ticket_id` với `unlinked_at IS NULL`. Gỡ liên kết là ghi `unlinked_at`, không xóa dòng. Bảng ticket không bị sửa.

### 5.4. Thông báo

**`incident_notices`**

| Cột | Quy tắc |
|---|---|
| `id`, `incident_id`, `update_id`, `user_id` | |
| `channel` | `IN_APP` (và `EMAIL` nếu làm PR tùy chọn) |
| `status` | `PENDING`, `SENDING`, `SENT`, `RETRY_SCHEDULED`, `FAILED`, `SKIPPED` |
| `attempts`, `next_attempt_at`, `last_error` | riêng cho từng dòng |
| `created_at`, `sent_at`, `read_at` | `read_at` chỉ do chính người nhận đặt, chỉ cho `IN_APP` |

Unique `(update_id, user_id, channel)`. Index cho hộp thư `(user_id, channel, created_at)` và cho tiến trình gửi `(status, next_attempt_at)`. Thông báo không chép nội dung; nội dung lấy từ bản cập nhật.

## 6. Trạng thái và quy trình

| Trạng thái | Chữ trên giao diện |
|---|---|
| `INVESTIGATING` | Đang xác minh |
| `IN_PROGRESS` | Đang xử lý |
| `RESTORED` | Đã khôi phục |
| `CANCELLED` | Đã hủy |

`INVESTIGATING` và `IN_PROGRESS` gọi chung là **đang mở**; `RESTORED` và `CANCELLED` là **đã kết thúc**.

### 6.1. Chuyển trạng thái

| Từ | Đến | Điều kiện |
|---|---|---|
| (chưa có) | `INVESTIGATING` | Tạo sự cố; sinh bản cập nhật `OPENED` công khai |
| `INVESTIGATING` | `IN_PROGRESS` | Nội dung công khai, giờ cập nhật tiếp theo |
| `INVESTIGATING`, `IN_PROGRESS` | `RESTORED` | Nội dung công khai |
| `INVESTIGATING`, `IN_PROGRESS` | `CANCELLED` | Lý do công khai (tạo nhầm hoặc xác minh không có sự cố) |
| `RESTORED` | `IN_PROGRESS` | Trong 24 giờ kể từ `restored_at`, có lý do; kind `REOPENED`; xóa `restored_at` ở sự cố, lịch sử vẫn giữ (**GIẢ ĐỊNH Q4**) |

Mọi chuyển khác bị từ chối. `CANCELLED` là kết thúc hẳn.

### 6.2. Thao tác không đổi trạng thái

- **Cập nhật tiến độ** (`PROGRESS`, công khai): chỉ khi đang mở.
- **Ghi chú nội bộ** (`INTERNAL_NOTE`): mọi trạng thái; không gửi thông báo, không đổi giờ hẹn.
- **Đổi khu vực** (`AREA_CHANGED`, công khai): chỉ khi đang mở.
- **Đổi người phụ trách, mức độ, tiêu đề** (`DETAILS_CHANGED`, nội bộ, có lý do): chỉ khi đang mở; không gửi thông báo.

### 6.3. Giờ cập nhật tiếp theo và giờ khôi phục dự kiến

- Mọi bản cập nhật **công khai** khi sự cố còn mở phải kèm `nextUpdateDueAt` ở tương lai.
- `estimatedRestoreAt` gửi theo nghĩa **thay thế**: giá trị gửi lên là dự kiến hiện hành; `null` nghĩa là "chưa xác định". Giao diện điền sẵn giá trị đang có. Nếu có giá trị thì phải ở tương lai. Không có giá trị mặc định.
- `workaround` cũng theo nghĩa thay thế.
- `updateOverdue = true` khi sự cố đang mở và `now > nextUpdateDueAt`. Không có tiến trình tự đổi trạng thái hay tự gửi tin (**GIẢ ĐỊNH Q7**).
- Khôi phục dự kiến đã qua mà sự cố còn mở: giao diện hiển thị "đã quá dự kiến", hệ thống không tự đổi.

### 6.4. Người phụ trách mất quyền

Nếu người phụ trách bị khóa hoặc mất vai trò Admin/Staff, sự cố giữ nguyên và trả `needsReassignment = true`; mọi Admin/Staff vẫn thao tác được và đổi người phụ trách.

## 7. Liên kết ticket và riêng tư

### 7.1. Quy tắc liên kết

- Chỉ Admin/Staff, thủ công, mỗi lần 1–50 ticket; cả lô thành công hoặc không có gì thay đổi.
- Không liên kết ticket `REJECTED`; không liên kết vào sự cố `CANCELLED`. Sự cố `RESTORED` vẫn nhận liên kết (phiếu đến muộn).
- Ticket nằm ngoài khu vực sự cố vẫn liên kết được; API trả `outsideArea = true` để giao diện cảnh báo.
- Ticket đang thuộc sự cố khác phải được gỡ trước.
- Liên kết và gỡ liên kết **không đổi** trạng thái, mức ưu tiên, người được giao, hạn, SLA hay lịch sử của ticket, và không tính là phản hồi đầu tiên (**GIẢ ĐỊNH Q3**). Được ghi lại trong bảng liên kết.
- Liên kết không tự gửi thông báo; người gửi ticket thấy sự cố ngay trên ticket và nhận các bản cập nhật sau đó.

### 7.2. Dữ liệu không được chảy giữa ticket và sự cố

- Không chép tự động tiêu đề, mô tả, comment, tệp hay tên người báo của ticket vào sự cố. Nội dung công khai do BQL tự viết; ô nhập phải nhắc "không ghi tên, số điện thoại, chi tiết cá nhân".
- API phía sinh viên **không có** danh sách ticket liên kết, số lượng ticket liên kết, hay bất kỳ thông tin nào về người báo khác. Sinh viên chỉ thấy ticket **của chính mình** đã được liên kết.
- Khôi phục hay hủy sự cố không đụng tới ticket nào.

### 7.3. Phía sinh viên

- Trước khi tạo ticket, frontend gọi `GET /api/users/me/incidents?state=ACTIVE` và hiển thị sự cố đang ảnh hưởng. Đây là gợi ý, **không chặn** việc gửi ticket.
- Chi tiết ticket (cả phía sinh viên và BQL) thêm trường `linkedIncident` (null nếu không có).
- Sau khi sự cố đã khôi phục mà phòng mình vẫn hỏng: dùng luồng ticket hiện có (tạo mới, hoặc báo chưa xong / yêu cầu mở lại).

## 8. Thông báo

### 8.1. Ai nhận

Tại thời điểm đăng một bản cập nhật công khai, tập người nhận là **hợp** của:

1. Cư dân của khu vực: tài khoản đang hoạt động, có vai trò sinh viên, có bản ghi phân phòng trên một nút thuộc cây con của khu vực, với `startDate <= T` và (`endDate` null hoặc `endDate > T`).
2. Người gửi các ticket đang được liên kết (**GIẢ ĐỊNH Q2**), nếu đang hoạt động và có vai trò sinh viên.
3. Riêng `RESTORED`, `REOPENED`, `CANCELLED`, `AREA_CHANGED`: mọi người đã từng nhận thông báo của sự cố này và vẫn đang hoạt động (**GIẢ ĐỊNH Q2**).

Quy tắc thêm:

- Chỉ tài khoản có vai trò sinh viên mới nhận. Tài khoản chỉ có vai trò Admin hoặc Staff theo dõi qua màn điều phối. Tài khoản có vai trò Manager **không** nhận, kể cả khi đồng thời là sinh viên, theo quy tắc "Manager không nhận bản tin chung"; quyền tự mở xem của họ vẫn theo vai trò sinh viên.
- Người chuyển vào khu vực sau đó nhận các bản cập nhật **từ sau** khi chuyển vào, và vẫn đọc được toàn bộ dòng thời gian công khai.
- Không phát tới topic chung (`/topic/notifications`).

### 8.2. Loại trùng

- **Cha–con:** khi lưu khu vực, bỏ mọi nút có tổ tiên cũng được chọn (chọn "tòa A" và "tầng 3 tòa A" thì chỉ lưu "tòa A").
- **Người:** tập người nhận là tập theo `userId`; một người có nhiều bản ghi phân phòng hoặc thuộc cả ba nhóm ở 8.1 chỉ nhận một lần.
- **Database:** unique `(update_id, user_id, channel)` là chốt cuối.
- Không suy cấp của nút từ số `level` của loại nút; chỉ đi theo quan hệ cha–con.
- Truy vấn theo danh sách phòng chia lô tối đa 1.000 ID (SQL Server giới hạn số tham số).

`recipientCount = 0` vẫn đăng được (khu vực chưa có người ở); API trả số 0 để giao diện cảnh báo.

### 8.3. Giao hàng in-app (kênh bắt buộc, **GIẢ ĐỊNH Q1**)

Trong **một transaction**: khóa sự cố → kiểm tra quyền, biên nhận idempotency, rồi version → ghi sự cố, bản cập nhật → tính người nhận → ghi một dòng `incident_notices` (`IN_APP`, `SENT`) cho mỗi người → ghi biên nhận idempotency. Commit thất bại thì không có gì được đăng và API trả lỗi. Không có trạng thái "đã đăng nhưng chưa giao".

**Đường cập nhật bắt buộc phía giao diện** là tải lại định kỳ: gọi `unread-count` khi mở trang, khi cửa sổ được chọn lại và mỗi 60 giây (con số đề xuất).

**Tùy chọn (cắt được):** sau commit, gửi tín hiệu WebSocket tới `/user/queue/notifications` của từng người nhận. Chỉ làm khi frontend đồng ý thêm thư viện WebSocket.

```json
{ "type": "INCIDENT_INVALIDATION", "incidentId": "…", "updateId": "…" }
```

Tín hiệu chỉ để frontend tải lại; không chứa nội dung. Mất tín hiệu không mất tin. Lỗi gửi tín hiệu ghi vào log ứng dụng, **không** tính là bằng chứng giao hàng và không làm hỏng việc đăng.

### 8.4. Nhật ký gửi và lỗi

- Nhật ký là bảng `incident_notices` cộng `recipient_count` của bản cập nhật; BQL xem qua API giao hàng (mục 10.3).
- `SENT` với `IN_APP` nghĩa là **đã nằm trong hộp thông báo**; với `EMAIL` nghĩa là **máy chủ thư đã nhận**. Cả hai đều không nghĩa là đã đọc.
- Lỗi của kênh in-app là lỗi cả thao tác đăng: người đăng thấy ngay, log ứng dụng ghi kèm `traceId`; không có thông báo một phần.
- `read_at` chỉ phục vụ số chưa đọc của chính sinh viên; không đưa vào API phía BQL hay KPI.

### 8.5. Không gửi hai lần

| Tình huống | Cơ chế |
|---|---|
| Bấm đúp, mạng chập chờn, client gửi lại | Cùng `Idempotency-Key` trả lại kết quả cũ với `replayed = true`, không tạo bản cập nhật mới |
| Hai người cùng cập nhật | `expectedVersion`: người sau nhận 409 |
| Cùng key, nội dung khác | 409 |
| Lỗi lập trình hoặc chạy song song | Unique `(incident_id, sequence)` và `(update_id, user_id, channel)` |

Biên nhận được kiểm tra **trước** `expectedVersion`, để lần gửi lại hợp lệ không bị 409 vì chính lần đầu đã tăng version. Thao tác tạo chưa có ID sự cố nên dùng một `resource_id` cố định và lưu ID sự cố đã tạo trong kết quả của biên nhận; hai request tạo chạy song song cùng key được chặn bằng unique của biên nhận, request thua trả lại kết quả của request thắng. Biên nhận giữ ít nhất 30 ngày, như ticket.

### 8.6. Email (PR tùy chọn, cắt đầu tiên)

Chỉ làm khi kênh in-app đã xong và đã gửi thử thành công qua một máy chủ thư thật hoặc máy chủ thư thử nghiệm. Tắt mặc định bằng cấu hình.

- Dòng `EMAIL`, `PENDING` được ghi cùng transaction với dòng in-app.
- Tiến trình nền nhận **từng dòng** bằng một transaction ngắn (`SENDING`), gửi **ngoài** transaction, ghi kết quả bằng transaction thứ hai.
- Thử lại sau 1, 5, 15, 60, 240 phút, tính riêng từng dòng; hết lượt thì `FAILED`. Tách lịch này thành thành phần dùng chung với ticket.
- Kiểm tra lại tài khoản ngay trước khi gửi; không còn hợp lệ thì `SKIPPED`.
- Dòng kẹt `SENDING` quá 10 phút được thử lại.
- Giới hạn đã biết: nếu máy chủ thư đã nhận nhưng tiến trình chết trước khi ghi `SENT`, người đó có thể nhận hai thư. Không cam kết "đúng một lần" cho email.
- Thư chỉ gồm mã sự cố, tiêu đề, trạng thái, đường dẫn đăng nhập.

## 9. Phân quyền

Theo quy tắc của chủ dự án: Admin toàn quyền; Staff vận hành; Manager chỉ đọc báo cáo, số liệu và không nhận bản tin chung; sinh viên chỉ thấy việc liên quan tới mình.

### 9.1. Ma trận

| Hành động | Admin | Staff | Manager | Sinh viên |
|---|---|---|---|---|
| Tạo, cập nhật, đổi trạng thái, đổi khu vực, đổi người phụ trách | Có | Có (**GIẢ ĐỊNH Q5**) | Không | Không |
| Liên kết / gỡ ticket | Có | Có | Không | Không |
| Xem danh sách, chi tiết, ghi chú nội bộ, nhật ký gửi | Có | Có | Không | Không |
| Xem số liệu tổng hợp | Có | Có | Có | Không |
| Xem danh sách bản ghi sau số liệu | Có | Có | Không | Không |
| Xem sự cố liên quan, dòng thời gian công khai, hộp thông báo của mình | Của mình | Của mình | Không | Của mình |

### 9.2. Sự cố "liên quan" tới một sinh viên

Đúng một trong ba: đang cư trú trong khu vực của sự cố; hoặc là người gửi một ticket đang được liên kết; hoặc đã từng nhận thông báo của sự cố. Quy tắc nằm ở **một** lớp chính sách (`IncidentAccessPolicy`) dùng chung cho danh sách, chi tiết, trường `linkedIncident` và việc tính người nhận (người nhận còn phải qua điều kiện vai trò ở mục 8.1).

Phản hồi: sự cố hoặc thông báo không tồn tại → 404; tồn tại nhưng không liên quan hoặc của người khác → 403. Cách trả này khớp với thay đổi phân quyền đang làm trên nhánh `role-access-policy`.

### 9.3. Phối hợp với thay đổi phân quyền đang làm

Nhánh `role-access-policy` **chưa merge** khi viết spec và có thể còn đổi; spec này không sửa nhánh đó. Khi triển khai:

- Mỗi endpoint mới phải được khai báo vai trò trong cấu hình bảo mật theo cách của nhánh đó, đồng thời có kiểm tra ở controller hoặc service.
- Nếu làm tín hiệu WebSocket: dùng đúng đích `/user/queue/notifications`, không thêm đích mới.
- Tên vai trò so khớp theo quy ước của nhánh sau khi merge.
- Vì Staff không được liệt kê toàn bộ người dùng, màn tạo sự cố dùng `GET /api/incidents/owner-candidates`, chỉ trả ID và họ tên của Admin/Staff đang hoạt động.

## 10. API và hợp đồng frontend

### 10.1. Quy ước chung

- Xác thực như các API hiện có. ID là UUID. Thời điểm là chuỗi ISO-8601 có `Z`; giao diện đổi sang `Asia/Ho_Chi_Minh`.
- Bọc trả về: `{ "code": 200, "message": "…", "result": … }`.
- Phân trang: `page` từ 0, `size` mặc định 20, tối đa 100; `result` là trang Spring với `content`, `totalElements`, `totalPages`, `number`, `size`.
- Người thực hiện luôn lấy từ phiên đăng nhập, không nhận từ client.
- Mọi `POST`, `PUT`, `PATCH` của BQL trên sự cố **bắt buộc** header `Idempotency-Key` (tối đa 150 ký tự), trừ `recipient-preview`. Giữ nguyên key khi thử lại cùng một thao tác; đổi key khi nội dung đổi.
- Trong response sự cố, trường nullable luôn có mặt với giá trị `null`, không bị lược bỏ.
- Thao tác đổi sự cố trả `IncidentDetail` mới nhất kèm `replayed`; liên kết và gỡ ticket trả danh sách liên kết, gọi lại cùng key không làm lần hai.

### 10.2. Kiểu dữ liệu

```json
// IncidentDetail (BQL)
{
  "id": "…", "code": "SC-000001", "version": 3,
  "type": "WATER", "severity": "HIGH", "status": "IN_PROGRESS",
  "title": "Mất nước tầng 3 tòa A",
  "workaround": "Lấy nước tại bồn dự phòng ở sảnh tầng 1",
  "areas": [ { "nodeId": "…", "name": "Floor 3", "path": ["Building A", "Floor 3"] } ],
  "owner": { "id": "…", "fullName": "Nhân viên A" },
  "needsReassignment": false,
  "detectedAt": "2026-12-10T01:00:00Z",
  "createdAt": "2026-12-10T01:10:00Z",
  "nextUpdateDueAt": "2026-12-10T05:00:00Z",
  "updateOverdue": false,
  "estimatedRestoreAt": null,
  "restoredAt": null, "cancelledAt": null,
  "linkedTicketCount": 4,
  "lastRecipientCount": 42,
  "allowedActions": ["POST_UPDATE", "ADD_INTERNAL_NOTE", "RESTORE", "CANCEL", "CHANGE_AREAS", "EDIT_DETAILS", "LINK_TICKETS"],
  "replayed": false
}
```

- `IncidentSummary`: `id`, `code`, `type`, `severity`, `status`, `title`, `areas`, `owner`, `nextUpdateDueAt`, `updateOverdue`, `estimatedRestoreAt`, `linkedTicketCount`, `createdAt`.
- `IncidentUpdate`: `id`, `sequence`, `kind`, `visibility`, `message`, `fromStatus`, `toStatus`, `nextUpdateDueAt`, `estimatedRestoreAt`, `workaround`, `areas`, `actor {id, fullName}`, `occurredAt`, `recipientCount`.
- `allowedActions` do máy chủ tính: `POST_UPDATE`, `ADD_INTERNAL_NOTE`, `START_PROGRESS`, `RESTORE`, `CANCEL`, `REOPEN`, `CHANGE_AREAS`, `EDIT_DETAILS`, `LINK_TICKETS`. Nút trên giao diện dựa vào trường này; máy chủ vẫn kiểm tra lại.

```json
// MyIncidentDetail (sinh viên)
{
  "id": "…", "code": "SC-000001",
  "type": "WATER", "severity": "HIGH", "status": "IN_PROGRESS",
  "title": "Mất nước tầng 3 tòa A",
  "workaround": "Lấy nước tại bồn dự phòng ở sảnh tầng 1",
  "areas": [ { "nodeId": "…", "name": "Floor 3", "path": ["Building A", "Floor 3"] } ],
  "contactName": "Nhân viên A",
  "createdAt": "2026-12-10T01:10:00Z",
  "nextUpdateDueAt": "2026-12-10T05:00:00Z",
  "updateOverdue": false,
  "estimatedRestoreAt": null,
  "restoredAt": null, "cancelledAt": null,
  "affectsMyRoom": true,
  "myLinkedTickets": [ { "id": "…", "code": "TKT-000042", "status": "OPEN" } ],
  "updates": [ { "id": "…", "sequence": 1, "kind": "OPENED", "message": "…", "toStatus": "INVESTIGATING", "occurredAt": "…" } ]
}
```

`updates` chỉ gồm bản công khai, mới nhất trước, không có `actor`. `MyIncidentSummary`: `id`, `code`, `type`, `status`, `title`, `areas`, `nextUpdateDueAt`, `updateOverdue`, `estimatedRestoreAt`, `affectsMyRoom`.

Trường `linkedIncident` thêm vào chi tiết ticket: `{ "id", "code", "title", "status", "nextUpdateDueAt", "estimatedRestoreAt" }` hoặc `null`.

### 10.3. API điều phối (Admin, Staff)

| Method và đường dẫn | Dữ liệu gửi | Kết quả |
|---|---|---|
| `GET /api/incidents/owner-candidates` | | `[{id, fullName}]` |
| `POST /api/incidents/recipient-preview` | `areaNodeIds` | `{areas (đã chuẩn hóa), roomCount, recipientCount}` |
| `POST /api/incidents` | `type`, `severity`, `title`, `areaNodeIds` (1–50), `ownerId`, `detectedAt`, `message`, `workaround`, `nextUpdateDueAt`, `estimatedRestoreAt` | `IncidentDetail` |
| `GET /api/incidents` | Lọc: `status` (lặp được), `type`, `areaNodeId` (gồm cây con), `ownerId`, `updateOverdue`, `page`, `size` | Trang `IncidentSummary`; đang mở trước, quá hẹn trước, rồi giờ hẹn gần nhất |
| `GET /api/incidents/{id}` | | `IncidentDetail` |
| `GET /api/incidents/{id}/updates` | `page`, `size` | Trang `IncidentUpdate`, gồm nội bộ, mới nhất trước |
| `POST /api/incidents/{id}/updates` | `expectedVersion`, `visibility`, `message`; nếu `PUBLIC` thêm `nextUpdateDueAt`, `estimatedRestoreAt`, `workaround` | `IncidentDetail` |
| `POST /api/incidents/{id}/status` | `expectedVersion`, `targetStatus`, `message`; nếu đích là `IN_PROGRESS` thêm `nextUpdateDueAt`, `estimatedRestoreAt`, `workaround` | `IncidentDetail` |
| `PUT /api/incidents/{id}/areas` | `expectedVersion`, `areaNodeIds`, `message`, `nextUpdateDueAt`, `estimatedRestoreAt`, `workaround` | `IncidentDetail` |
| `PATCH /api/incidents/{id}` | `expectedVersion`, `reason`, và ít nhất một trong `ownerId`, `severity`, `title` | `IncidentDetail` |
| `GET /api/incidents/{id}/ticket-links` | | `[{ticketId, code, title, status, priority, reporterName, roomName, outsideArea, linkedBy, linkedAt}]` các liên kết hiện hành |
| `POST /api/incidents/{id}/ticket-links` | `ticketIds` (1–50) | Danh sách liên kết mới nhất |
| `POST /api/incidents/{id}/ticket-links/{ticketId}/unlink` | `reason` | Danh sách liên kết mới nhất |
| `GET /api/incidents/{id}/deliveries` | `updateId`, `channel`, `status`, `page`, `size` | Trang `{userId, fullName, roomName, updateSequence, channel, status, attempts, lastError, sentAt}` |
| `POST /api/incidents/{id}/deliveries/retry` | `updateId` — chỉ có khi làm email | Số dòng `FAILED` được đưa lại hàng đợi |

`Admin`, `Staff`, `Manager`: `GET /api/incidents/metrics` (mục 12). `Admin`, `Staff`: `GET /api/incidents/metrics/records`.

Tìm ticket để liên kết: dùng `GET /api/tickets?buildingNodeId=…&status=…` hiện có, gọi cho từng khu vực.

### 10.4. API sinh viên

| Method và đường dẫn | Dữ liệu gửi | Kết quả |
|---|---|---|
| `GET /api/users/me/incidents` | `state=ACTIVE` (đang mở) hoặc `ENDED`, `page`, `size` | Trang `MyIncidentSummary` |
| `GET /api/users/me/incidents/{id}` | | `MyIncidentDetail` |
| `GET /api/users/me/incident-notices` | `unreadOnly`, `page`, `size` | Trang `{id, incidentId, incidentCode, title, status, kind, message, createdAt, readAt}`, mới nhất trước |
| `GET /api/users/me/incident-notices/unread-count` | | `{count}` |
| `POST /api/users/me/incident-notices/{noticeId}/read` | | Thông báo đã có `readAt`; gọi lại không đổi giờ đọc đầu tiên |

### 10.5. Lỗi

Thân lỗi hiện có chỉ gồm `code` (trùng mã HTTP) và `message`; lỗi kiểm tra trường có thêm `result: [{field, message, rejectedValue}]`. Vì thiếu mã lỗi, frontend đang phải nhận diện lỗi ticket bằng cách so khớp câu tiếng Anh. Spec này **thêm** một trường tùy chọn `errorCode` vào thân lỗi sinh từ `ErrorCode` (không đổi trường cũ; response thành công không có trường này). Bộ đọc lỗi của frontend đã tìm sẵn trường `errorCode`.

```json
{ "code": 409, "errorCode": "ICD-004", "message": "Incident version conflict, please reload" }
```

| HTTP | `errorCode` | Khi nào | Frontend nên làm |
|---|---|---|---|
| 400 | `ICD-001` | Thiếu hoặc sai trường (độ dài, thời điểm không ở tương lai, khu vực rỗng, người phụ trách không hợp lệ, thiếu `Idempotency-Key`/`expectedVersion`) | Hiện lỗi tại form |
| 403 | `ICD-002` | Sai vai trò, sự cố không liên quan, thông báo của người khác | Hiện "không có quyền" |
| 404 | `ICD-003` | Không có sự cố, nút, ticket hoặc thông báo | Quay về danh sách |
| 409 | `ICD-004` | `expectedVersion` cũ | Tải lại chi tiết, cho người dùng xem trước khi gửi lại |
| 409 | `ICD-005` | Chuyển trạng thái không hợp lệ, hết hạn mở lại | Tải lại chi tiết |
| 409 | `ICD-006` | Ticket đã thuộc sự cố khác hoặc đã bị từ chối (message nêu mã ticket) | Cho bỏ chọn ticket đó |
| 409 | `ICD-007` | Dùng lại key với nội dung khác | Lỗi lập trình phía client; sinh key mới sau khi tải lại |

Gặp 409 không tự gửi lại.

## 11. Frontend cần đáp ứng

Yêu cầu hành vi, không quy định bố cục.

**Điều phối (BQL):** danh sách sự cố đang mở, nổi bật sự cố quá hẹn; form tạo có chọn khu vực trên cây tòa nhà, **bắt buộc xem số người sẽ nhận** trước khi bấm đăng; ô giờ khôi phục có lựa chọn "Chưa xác định" và là mặc định; chi tiết với dòng thời gian (nhãn rõ "nội bộ"), các nút theo `allowedActions`; liên kết ticket từ danh sách lọc theo khu vực, cảnh báo ticket ngoài khu vực; xem nhật ký gửi.

**Sinh viên:** khối "sự cố đang ảnh hưởng bạn" ở trang chủ và **trước form tạo ticket**; chi tiết với đầu mối, phương án tạm thời, giờ cập nhật tiếp theo (hoặc "đã quá giờ hẹn"), giờ khôi phục dự kiến hoặc "Chưa xác định", dòng thời gian, ticket của mình đã liên kết; hộp thông báo với số chưa đọc; luôn còn nút gửi phiếu cho trường hợp riêng.

**Chung:** khóa nút khi đang gửi; giữ cùng `Idempotency-Key` khi thử lại; chỉ báo thành công khi API trả thành công; tải lại định kỳ theo mục 8.3. Nếu có làm WebSocket thì nhận tín hiệu `INCIDENT_INVALIDATION` chỉ để tải lại sớm hơn.

### 11.1. Khớp với frontend hiện có

| Frontend hiện có | Yêu cầu cho sự cố |
|---|---|
| Khu `/platform/...` cho Admin, Staff, Manager; khu `/student/...` cho vai trò `User` | Màn điều phối đề xuất `/platform/operations/incidents`, mục menu trong nhóm "Operations"; màn sinh viên đề xuất `/student/incidents` |
| Menu `/platform` chung cho cả ba vai trò | Ẩn mục sự cố với Manager; kiểm tra theo **mọi** vai trò của tài khoản, không chỉ vai trò đầu tiên. Cờ `canViewIncidents`, `canResolveIncidents` đã khai báo sẵn khớp ma trận 9.1 |
| Menu ticket đang ghi "Phiếu Bảo trì & Sự cố" | Gọi tính năng này là **"Sự cố diện rộng"** để không lẫn với phiếu |
| Form tạo phiếu `create-request-modal` | Đặt khối "sự cố đang ảnh hưởng bạn" ở đầu form và ở trang chủ sinh viên |
| Chuông thông báo trên khung sinh viên | Thêm tin sự cố từ `incident-notices` và số chưa đọc từ `unread-count` |
| `PageResponse`, `generateIdempotencyKey`, bộ đọc lỗi `ticketErrors` | Dùng lại cho phân trang, `Idempotency-Key` và `errorCode` |
| `useBuildingTree`, `GET /api/building-nodes` | Dùng lại cho ô chọn khu vực |
| Quy ước trong `CONVENTION.md` của frontend | Một service và một file type riêng cho sự cố; chữ hiển thị có cả tiếng Việt và tiếng Anh |

## 12. Số liệu

Cohort: sự cố có `createdAt` trong `[from, to)`; lọc thêm theo `type`, `areaNodeId`. Sự cố `CANCELLED` được đếm riêng và loại khỏi các số đo dưới.

| Số đo | Định nghĩa |
|---|---|
| Thời gian tới bản tin đầu tiên | `occurredAt` của bản `OPENED` trừ `detectedAt`; trung vị và số mẫu |
| Từ phiếu đầu tiên tới bản tin đầu tiên | Chỉ sự cố có ticket liên kết được tạo trước bản `OPENED`; trung vị và số mẫu |
| Cập nhật đúng hẹn | Mỗi giờ hẹn do một bản công khai đặt ra là một "lời hẹn". Giữ hẹn nếu bản công khai tiếp theo (kể cả khôi phục, hủy) đăng không muộn hơn giờ đó; lỡ hẹn nếu đăng muộn, hoặc chưa đăng và giờ đã qua. Lời hẹn chưa tới hạn và chưa được thay thì không tính |
| Thời gian khôi phục | `restoredAt` trừ `detectedAt`; trung vị và số mẫu |
| Cư dân được thông báo | Số người khác nhau có thông báo; **không** gọi là số người đã đọc |
| Thông báo theo trạng thái | Đếm theo kênh và `status` |

Không có mẫu thì tỷ lệ và thời lượng là `null`, giao diện hiện "Chưa đủ dữ liệu". `metrics/records` trả từng sự cố hoặc từng lời hẹn kèm mốc thời gian, `included` và lý do loại, dùng cùng điều kiện với số tổng hợp.

## 13. Kế hoạch kiểm thử và nghiệm thu

Ba tầng: unit test cho quy tắc thuần (chuyển trạng thái, chuẩn hóa khu vực, quyền xem, lời hẹn) với đồng hồ cố định; integration test trên SQL Server cho transaction, unique, khóa đồng thời và migration; API test cho quyền và nội dung trả về, dùng lại bộ hỗ trợ test ticket. Test mock thuần không đủ làm bằng chứng cho đồng thời.

| Ca | Kịch bản | Kết quả bắt buộc |
|---|---|---|
| T01 | Tạo sự cố hợp lệ; thiếu trường; `detectedAt` tương lai; người phụ trách không phải Admin/Staff | Tạo đúng trạng thái, mã, bản `OPENED`; các trường hợp sai bị 400 và không ghi gì |
| T02 | Ma trận quyền mục 9.1 trên mọi endpoint, đủ bốn vai trò và chưa đăng nhập | Đúng cho/chặn; Manager chỉ vào được số liệu tổng hợp |
| T03 | Gọi tạo hai lần cùng key; cùng key khác nội dung | Một sự cố; lần hai `replayed`; khác nội dung 409 |
| T04 | Mỗi chuyển trạng thái hợp lệ và không hợp lệ; mở lại ở đúng mốc 24 giờ và sau mốc | Theo bảng 6.1 |
| T05 | Hai người cập nhật cùng version | Một thành công, một 409; một bản cập nhật |
| T06 | Chạy tạo → xử lý → khôi phục | Dòng thời gian đủ thứ tự, người, thời điểm; bản nội bộ không có ở phía sinh viên (AC-4) |
| T07 | Cập nhật công khai thiếu giờ hẹn; giờ hẹn quá khứ; quá giờ hẹn | Bị từ chối; `updateOverdue` đúng |
| T08 | Tạo và cập nhật với `estimatedRestoreAt = null`; đổi từ có giá trị về null | Lưu "chưa xác định", trường vẫn có trong response |
| T09 | Liên kết nhiều ticket; một ticket đã thuộc sự cố khác; ticket `REJECTED`; ticket ngoài khu vực | Cả lô hoặc không; lỗi đúng; cờ `outsideArea` |
| T10 | Liên kết, gỡ, liên kết đồng thời | Tối đa một liên kết hiện hành mỗi ticket; ticket không đổi trường nào |
| T11 | Hai sinh viên có ticket cùng sự cố; A đọc mọi API sự cố và ticket của mình | JSON của A không chứa tên, nội dung, tệp, comment, số lượng ticket của B (AC-2) |
| T12 | Ticket có comment nội bộ, được liên kết | Không có nội dung nội bộ nào ở sự cố, thông báo, tín hiệu, email (AC-2) |
| T13 | Sinh viên trong khu vực, ngoài khu vực, người gửi ticket liên kết, người đã từng nhận | Danh sách và chi tiết đúng mục 9.2; không liên quan thì 403 |
| T14 | Khôi phục sự cố khi ticket liên kết còn mở; sau đó sinh viên tạo ticket mới | Ticket không đổi; tạo ticket không bị chặn (AC-5) |
| T15 | Khu vực "tầng 3 tòa A" với cư dân tầng 3, tầng 2, tòa B, người đã chuyển đi, người nhận phòng tương lai, tài khoản khóa, Manager | Chỉ cư dân tầng 3 đang ở và đang hoạt động (AC-1) |
| T16 | Chọn cả tòa A và tầng 3 tòa A; một người có hai bản ghi phân phòng; người vừa là cư dân vừa gửi ticket | Khu vực chuẩn hóa còn tòa A; mỗi người một thông báo |
| T17 | Thu hẹp khu vực rồi khôi phục | Người đã từng nhận được tin đổi khu vực và khôi phục; không nhận tin tiến độ ở giữa |
| T18 | Đăng bản công khai; đăng ghi chú nội bộ | Số dòng thông báo bằng `recipientCount`; nội bộ không tạo thông báo |
| T19 | Lỗi khi ghi thông báo giữa chừng | Không có bản cập nhật, không đổi version, không có thông báo, không báo thành công |
| T20 | Gửi lại cùng thao tác cập nhật; chạy song song hai request cùng key | Không có thông báo trùng cho cùng người và cùng bản cập nhật (AC-3) |
| T21 | (Nếu làm email) máy chủ thư lỗi cho một người, thành công cho người khác; thử lại; hết lượt | Người lỗi được thử lại riêng; người thành công không nhận lại; `FAILED` nhìn thấy được |
| T22 | Đọc và đánh dấu đọc thông báo của người khác | 403; không đổi dữ liệu |
| T23 | (Nếu làm tín hiệu WebSocket) đăng ký nghe sai đích; nội dung tín hiệu | Bị chặn theo chính sách chung; tín hiệu chỉ có ID |
| T24 | Dữ liệu kiểm soát gồm sự cố đúng hẹn, lỡ hẹn, hủy, chưa đủ mẫu | Số đo và bản ghi khớp; không có số điền sẵn |
| T25 | Kịch bản bảo vệ: sinh viên A301 báo mất nước → BQL tạo sự cố tầng 3, liên kết phiếu → cư dân tầng 3 nhận, tầng khác không → khôi phục → vòi phòng A301 vẫn hỏng, phiếu tiếp tục → tài khoản khác không xem được dữ liệu riêng, gửi lại không sinh tin trùng | Chạy trọn trên API |
| T26 | UAT có giao diện: người điều phối làm T25 trên màn hình; sinh viên tìm được giờ cập nhật tiếp theo | Ghi số người, số tác vụ, lỗi; không suy ra tỷ lệ thị trường |

Hiệu năng: đo thời gian đăng một bản cập nhật với 2.000 người nhận; mục tiêu đề xuất dưới 5 giây. Không đạt thì ghi thông báo theo lô trong cùng transaction trước khi nghĩ tới xử lý nền.

## 14. Phụ thuộc và rủi ro

### 14.1. Dữ liệu phân phòng

Người nhận được tính từ bản ghi phân phòng, và phần này đang có lỗi đã biết. Thiết kế né như sau:

| Vấn đề của dữ liệu | Cách thiết kế xử lý | Còn phải làm |
|---|---|---|
| Bộ đếm số người trong phòng có thể không khớp bản ghi phân phòng | Không dùng bộ đếm; đếm từ bản ghi | |
| Trạng thái đơn chuyển phòng không bảo đảm sinh viên đã thực sự chuyển | Chỉ tin bản ghi phân phòng | Sửa luồng chuyển phòng (công việc riêng) |
| Tự động xếp phòng chưa chạy đúng với mọi trạng thái phòng | Dữ liệu demo tạo bằng xếp phòng thủ công | Sửa xếp phòng (công việc riêng) |
| Các nơi trong mã định nghĩa "đang ở" khác nhau | Một điều kiện duy nhất ở mục 8.1 | |
| Bản ghi phân phòng dùng giờ địa phương của máy chủ, sự cố dùng UTC | Đổi `T` sang cùng múi giờ mà phân phòng đang ghi trước khi so sánh; có test | Xác nhận múi giờ máy chủ triển khai |
| Cấp của loại nút không thống nhất | Chỉ đi theo quan hệ cha–con | |

Trước UAT, chạy một kiểm tra **chỉ đọc**: người có hơn một phân phòng đang hiệu lực; phân phòng trỏ vào nút không phải phòng; phòng không nối lên được tòa; cư dân đang ở nhưng tài khoản không có vai trò sinh viên. Dữ liệu sai thì người nhận sai, dù mã đúng.

### 14.2. Phụ thuộc khác

- **Thay đổi phân quyền** (`role-access-policy`) phải merge trước PR đầu tiên của sự cố.
- **Module ticket mới** phải đang bật để diễn bước "phiếu tiếp tục xử lý" của kịch bản bảo vệ; bản thân liên kết không phụ thuộc.
- **Frontend** nằm ở repo riêng, do một lập trình viên khác làm. Với giả định Q1 (a), không có màn sinh viên thì thông báo không tới được ai, nên cần người đó xác nhận làm kịp.

### 14.3. Rủi ro lịch

Hạn cuối giả định khoảng 27/12/2026, khóa tính năng khoảng 20/12/2026. Chi tiết và thứ tự cắt giảm nằm trong kế hoạch triển khai.

## 15. Phần người triển khai được tự quyết

Tên lớp, DTO, cấu trúc package theo module sẵn có; cách lưu `area_snapshot`; index và tối ưu truy vấn; bố cục giao diện — miễn giữ hợp đồng API, quyền, quy tắc thời gian, người nhận và các bất biến ở trên. Không khai báo kiểu lồng nhau; mỗi lớp công khai có tài liệu hợp đồng.
