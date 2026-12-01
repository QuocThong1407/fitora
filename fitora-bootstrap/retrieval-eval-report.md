
# Báo cáo đo retrieval accuracy

- Tiêu chí hit: top-5 có >=1 sản phẩm thỏa điều kiện
- Precision@5: số sản phẩm thỏa điều kiện trong top-5 chia 5, trung bình theo câu
- MRR: trung bình 1/rank của kết quả đúng đầu tiên (miss = 0)
- Mục tiêu G1: hit rate >= 80%

## Theo bộ câu hỏi

| Bộ | Số câu | Hit rate | Precision@5 | MRR |
|---|---|---|---|---|
| Dễ | 40 | 40/40 (100.0%) | 0.900 | 1.000 |
| Khó | 30 | 29/30 (96.7%) | 0.813 | 0.944 |
| **Tổng** | 70 | 69/70 (98.6%) | 0.863 | 0.976 |

G1 (tổng): ĐẠT

## Theo nhóm

| Nhóm | Số câu | Hit rate | Precision@5 | MRR |
|---|---|---|---|---|
| Dễ / A-category | 11 | 11/11 (100.0%) | 0.945 | 1.000 |
| Dễ / B-styleTag | 9 | 9/9 (100.0%) | 0.956 | 1.000 |
| Dễ / C-category+tag | 8 | 8/8 (100.0%) | 0.800 | 1.000 |
| Dễ / D-gender | 12 | 12/12 (100.0%) | 0.883 | 1.000 |
| Khó / E-tu-nhien | 10 | 10/10 (100.0%) | 0.780 | 1.000 |
| Khó / F-khong-dau | 10 | 9/10 (90.0%) | 0.740 | 0.833 |
| Khó / G-teen-code | 10 | 10/10 (100.0%) | 0.920 | 1.000 |

## Câu hit nhưng không đứng đầu (rank > 1)

- g10 rank=3: quan tay nam di lam

## Câu miss

### g06 (Khó / F-khong-dau)
- Câu hỏi: ao so mi cong so
- Kỳ vọng: category=Áo sơ mi, tag=công sở

| # | Tên | Category | Gender | Tags | Score |
|---|---|---|---|---|---|
| 1 | Đầm sơ mi thắt eo | Đầm | FEMALE | công sở, thanh lịch | 0.663 |
| 2 | Áo sơ mi unisex tay ngắn cổ trụ | Áo sơ mi | UNISEX | tối giản, casual | 0.662 |
| 3 | Áo sơ mi unisex sọc dọc oversize | Áo sơ mi | UNISEX | casual, dạo phố | 0.659 |
| 4 | Áo sơ mi nữ kẻ sọc oversize | Áo sơ mi | FEMALE | casual, vintage | 0.652 |
| 5 | Áo sơ mi nam flannel caro | Áo sơ mi | MALE | casual, vintage | 0.646 |

