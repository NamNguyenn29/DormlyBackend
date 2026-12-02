# Dormly Phase 3 — Kế hoạch triển khai module Incident (sự cố diện rộng)

**Ngày:** 02/12/2026

**Spec:** [2026-12-02-phase3-incident-design.md](../specs/2026-12-02-phase3-incident-design.md). Các số mục, mã câu hỏi `Q1`–`Q7` và mã ca kiểm thử `T01`–`T26` dưới đây trỏ vào spec đó.

**Trạng thái:** chưa bắt đầu. Đây là kế hoạch ở mức pull request (PR); mỗi PR cần được chẻ nhỏ thành bước test-trước khi bắt tay làm.

**Viết tắt:** BQL là ban quản lý ký túc xá; ticket là phiếu báo hỏng; SLA là hạn phản hồi và hạn xử lý của ticket; UAT là người dùng chạy thử theo kịch bản để nghiệm thu; `FE` là việc phía giao diện; `INC-01`–`INC-08` là tám mục công việc sự cố trong đề xuất (spec mục 2.1).

**Giả định lịch:** khóa tính năng khoảng 20/12/2026, hạn cuối khoảng 27/12/2026, hai người cho phần backend (một người dành chính cho sự cố, người kia sửa các việc nền tảng); màn hình do một lập trình viên khác làm ở repo frontend riêng.

**Đơn vị cỡ:** ngày công của một người, là ước lượng của người soạn, chưa được đội xác nhận.

## 1. Điều kiện bắt đầu

| Điều kiện | Cần trước | Hạn đề xuất |
|---|---|---|
| Chủ dự án trả lời `Q1` (kênh thông báo), `Q2` (người nhận), `Q3` (SLA của ticket đã liên kết); không trả lời thì làm theo giả định | I3, I4 | 07/12 |
| Thay đổi phân quyền (nhánh `role-access-policy`) đã merge vào `main` | I1 | 07/12 |
| Người làm frontend đã đọc hợp đồng API (spec mục 10, 11) và xác nhận kịp màn sinh viên trước 18/12 | FE1, FE2, và giả định `Q1` | 07/12 |
| Lỗi phân phòng đã sửa hoặc dữ liệu demo đã qua kiểm tra chỉ đọc (spec 14.1) | I8, UAT | 16/12 |

## 2. Các pull request

Mỗi PR tự chứa test của nó, khai báo quyền cho endpoint nó thêm, và xanh khi chạy toàn bộ test.

| PR | Nội dung | Cỡ | Cần trước | Kiểm thử |
|---|---|---|---|---|
| **I1** Nền dữ liệu và tạo/xem sự cố | Migration cho `incidents`, `incident_areas`, `incident_updates`; sequence mã `SC-`; enum; chuẩn hóa khu vực cha–con; chuyển hàm lấy cây con sang `BuildingNodeService`; tách phần băm idempotency thành tiện ích chung; thêm trường `errorCode` vào thân lỗi; `owner-candidates`, tạo, danh sách, chi tiết, dòng thời gian; `IncidentAccessPolicy` phía BQL | 2,5 | Điều kiện phân quyền | T01–T03 |
| **I2** Cập nhật và trạng thái | Cập nhật công khai/nội bộ, chuyển trạng thái, mở lại 24 giờ, đổi khu vực, đổi chi tiết, giờ hẹn, giờ khôi phục "chưa xác định", `allowedActions`, kiểm tra version | 1,5 | I1 | T04–T08 |
| **I3** Người nhận và thông báo in-app | Bảng `incident_notices`; truy vấn cư dân theo danh sách phòng; ghi thông báo cùng transaction đăng (cả tạo, cập nhật, trạng thái, khu vực); tín hiệu WebSocket sau commit (tùy chọn, chỉ làm khi frontend dùng); `recipient-preview`; hộp thông báo, số chưa đọc, đánh dấu đọc; API nhật ký gửi | 2,5 | I2 | T15–T20, T22, T23 |
| **I4** Liên kết ticket | Bảng `incident_ticket_links`; liên kết/gỡ/xem; trường `linkedIncident` trên chi tiết ticket | 1,5 | I1 | T09, T10, T12 |
| **I5** Phía sinh viên | Danh sách và chi tiết sự cố của tôi; quyền xem theo ba điều kiện; thêm người gửi ticket liên kết vào tập người nhận | 1 | I3, I4 | T11, T13, T14 |
| **I6** Số liệu | `metrics` và `metrics/records`; quyền Manager | 1 | I2, I3, I4 | T24 |
| **I7** Email (**tùy chọn**) | Dòng `EMAIL`, tiến trình gửi theo từng người, lịch thử lại dùng chung, API gửi lại, cờ tắt mặc định | 2 | I3, và đã gửi thử được thư thật | T21 |
| **I8** Nghiệm thu và bàn giao | Test kịch bản bảo vệ trọn vẹn, đo 2.000 người nhận, dữ liệu demo tách riêng, tài liệu bàn giao API cho frontend, kịch bản UAT | 1,5 | I5, I6 | T25, T26 |
| **FE1** Màn điều phối | Danh sách, tạo (xem trước số người nhận), chi tiết, cập nhật, liên kết ticket, nhật ký gửi | 3–4 | Hợp đồng API (spec mục 10); chạy thật cần I1–I4 | T26 |
| **FE2** Màn sinh viên | Khối sự cố trước form ticket, chi tiết, hộp thông báo | 2 | Như trên; chạy thật cần I3, I5 | T26 |

Tổng backend bắt buộc: **11,5 ngày công**; thêm 2 nếu làm email. Frontend: 5–6 ngày công, con số kém chắc nhất vì người làm màn hình chưa xác nhận.

## 3. Thứ tự và việc làm song song

```text
I1 ──> I2 ──> I3 ──┐
 │                 ├──> I5 ──┐
 └──> I4 ──────────┘         ├──> I8
              I6 (sau I2, I3, I4) ──┘
              I7 (sau I3, tùy chọn)
FE1, FE2: bắt đầu ngay khi spec được duyệt, dùng dữ liệu giả theo hợp đồng API
```

- **Song song được:** I4 với I2–I3 (khác bảng, khác API); FE1 và FE2 với toàn bộ backend; I6 với I5.
- **Không song song:** I2 → I3, vì cùng sửa đường đăng bản cập nhật.
- Khi I3 và I4 cùng đang làm, I5 là nơi nối hai bên; không PR nào trong hai PR đó tự thêm người gửi ticket vào người nhận.
- Migration của mỗi PR đặt tên theo thời điểm tạo và phải lớn hơn phiên bản đã có trên `main` tại lúc merge.

## 4. Lịch đề xuất

| Ngày | Người làm sự cố | Song song |
|---|---|---|
| 07–09/12 | I1 | Người kia: việc nền tảng (phân quyền, ticket, phân phòng). Frontend: FE1 với dữ liệu giả |
| 09–10/12 | I2 | |
| 11–15/12 | I3 | Người kia làm I4 |
| 15–16/12 | I5 | FE2 |
| 17/12 | I6 | |
| 18/12 | I8, phần test và số đo | Nối frontend với backend thật |
| **20/12** | **Khóa tính năng** | |
| 21–24/12 | I8 phần UAT, sửa lỗi | |
| 25–27/12 | Dự phòng, diễn tập; không thêm tính năng | |

**Nhận định thẳng:** từ 07/12 đến 18/12 có 10 ngày làm việc, ít hơn 11,5 ngày công backend. Lịch trên chỉ kịp nếu người thứ hai nhận I4 (1,5 ngày) trong khi vẫn còn việc nền tảng; không có thời gian đệm cho review và sửa lỗi trước 20/12. Không nên hứa email.

## 5. Mốc kiểm tra và thứ tự cắt giảm

| Mốc | Phải đạt | Không đạt thì |
|---|---|---|
| 09/12 | I1 đã merge; điều kiện phân quyền đã xong | Báo chủ dự án quyết giữ hay thu nhỏ sự cố |
| 15/12 | I3 đã merge: đăng tin đến đúng người | Cắt I7, I6; bỏ đổi khu vực và đổi chi tiết khỏi màn hình |
| 18/12 | I5 đã merge, chạy được T25 qua API | Chỉ giữ tạo → cập nhật → thông báo → khôi phục → liên kết; bảo vệ phần còn lại bằng test |

Thứ tự cắt: tín hiệu WebSocket → **I7** (email) → **I6** (số liệu; giữ dữ liệu để tính sau) → mở lại trong 24 giờ, đổi khu vực → màn nhật ký gửi (giữ API). **Không cắt:** đúng người nhận, không gửi trùng, riêng tư khi liên kết, không tự đóng ticket.

## 6. Hoàn thành khi

- Mọi ca `T01`–`T25` (trừ `T21` nếu không làm email) đạt trên SQL Server; kết quả được lưu làm bằng chứng.
- `T26` đã chạy với ít nhất một người điều phối và một sinh viên, hoặc ghi rõ vì sao chưa chạy được.
- Checklist `INC-01`–`INC-08` được đánh dấu theo bằng chứng, nói rõ phần backend và phần màn hình.
- Phần bị cắt được ghi lại trong tài liệu bàn giao.
