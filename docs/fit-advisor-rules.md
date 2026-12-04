# Quy tắc của Fit Advisor

Tác giả: Chuyễn. Reviewer: Thông. Ngày: 04/12/2026.
Nguồn: `FitAdvisorAgent`, `SizeRecommender`, `SizeFitStatus`, `fitora-bootstrap/fit-calibration-report.md` trên `develop` (đã đọc).

## 1. Luồng xử lý (intent `size_advice`)

1. Tin rỗng: hỏi lại "size của sản phẩm nào".
2. Embed tin hiện tại (chỉ tin này, không dùng lịch sử), tìm TOP_K=3 sản phẩm trong bảng `product_embeddings` (bean `productRetriever`), không lọc giới/giá.
3. Không có sản phẩm: nhờ nói rõ tên.
4. Kiểm tra độ chắc chắn: điểm top 1 >= MIN_SCORE (0,70) và cách top 2 >= MIN_GAP (0,03), hoặc chỉ có 1 kết quả. Không chắc: liệt kê tên các ứng viên và hỏi "món nào".
5. Top 1 chưa có bảng size: nói thẳng chưa có bảng size.
6. Chưa có số đo của user (hoặc không có userId): nhắc bổ sung số đo vào hồ sơ.
7. `SizeRecommender` chọn size; trả `SIZE_ADVICE`.

## 2. SizeRecommender (không LLM, không Spring)

- Dùng 3 số đo: ngực, eo, mông. Bỏ qua số đo user thiếu hoặc bảng size không có cột đó.
- Mỗi số đo: lấy size nhỏ nhất có giá trị bảng >= số đo - 1,0 cm (`TOLERANCE_CM`).
- Size cuối là size lớn nhất trong các size tìm được.
- Có số đo vượt size lớn nhất: `TOO_LARGE`, không có size.
- Không dùng được số đo nào: `NO_MEASUREMENTS`.
- Chiều cao và cân nặng chỉ thêm ghi chú khi nằm ngoài khoảng của size đã chọn, không đổi size.

| Status | Ý nghĩa | Kết quả cho khách |
|---|---|---|
| RECOMMENDED | Có size | "Mình gợi ý size X dựa trên ..." kèm ghi chú |
| TOO_LARGE | Số đo lớn hơn size lớn nhất | "Chưa có size nào vừa" kèm ghi chú |
| NO_MEASUREMENTS | Không có số đo dùng được | Nhắc bổ sung số đo |

Dữ liệu trả về (`SIZE_ADVICE`): `productId`, `productName`, `status`, `size` (nếu có), `usedMeasurements`, `notes`.

## 3. Hiệu chỉnh ngưỡng (17 câu)

Bộ câu: 8 câu rõ tên, 3 câu không dấu, 4 câu mơ hồ, 2 câu không có sản phẩm. 11 câu có đáp án, top 1 đúng cả 11.

Kết quả tại MIN_SCORE 0,70 và MIN_GAP 0,03:

| Chốt đúng | Chốt sai | Hỏi lại thừa | Chốt nhầm | Hỏi đúng |
|---|---|---|---|---|
| 11 | 0 | 0 | 1 | 5 |

- Câu chốt nhầm: n02 "áo len cổ lọ size nào" (kho không có áo len). Điểm 0,734, gap 0,055, nên vẫn qua ngưỡng và trả về Đầm len dệt kim. Tính từ bảng trong báo cáo.
- Nâng MIN_GAP lên 0,08 hết chốt nhầm nhưng bắt hỏi lại 1 câu có đáp án (d03, gap 0,043).
- Nâng MIN_SCORE lên 0,75 hoặc 0,80 làm hỏi lại thừa 1 câu; chọn 0,70 và 0,03 vì không chốt sai, không hỏi thừa.
- Gap tách nhóm đúng và nhóm mơ hồ tốt hơn điểm tuyệt đối. Nhóm đúng gap từ 0,043 trở lên; nhóm mơ hồ gap từ 0,003 đến 0,019 (trừ n02).

Mẫu nhỏ (17 câu), cần đo lại khi đổi model embedding hoặc thêm sản phẩm.

## 4. Lỗi

Lỗi khi embed, tìm hoặc đọc dữ liệu: trả câu xin lỗi, `metadata.error = upstream_failure`, run bị tính FAILED (503).

## 5. Giới hạn đã biết

- Nhận diện sản phẩm chỉ dựa trên tin hiện tại. Hỏi "còn size đó thì sao" mà không nêu tên món sẽ phải hỏi lại.
- Chỉ xét top 1 khi đủ chắc; không so nhiều món.
- Không lọc theo giới của khách.
- Món không có trong kho nhưng gần nghĩa (như n02) vẫn có thể bị chốt nhầm.
