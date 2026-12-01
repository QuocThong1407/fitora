
# Báo cáo hiệu chỉnh ngưỡng Fit Advisor

- top-K = 3, gap = score top-1 - score top-2
- expected = null nghĩa là đáp án đúng là hỏi lại

## Từng câu

| Id | Loại | Câu hỏi | Kỳ vọng | Top-1 | Score1 | Score2 | Gap | Top-1 đúng |
|---|---|---|---|---|---|---|---|---|
| c01 | ro-ten | Áo sơ mi nam Oxford trắng tay dài mặc size gì | Áo sơ mi nam Oxford trắng tay dài | Áo sơ mi nam Oxford trắng tay dài | 0.890 | 0.736 | 0.153 | đúng |
| c02 | ro-ten | mình nên mặc size nào với đầm bodycon ôm dáng | Đầm bodycon ôm dáng | Đầm bodycon ôm dáng | 0.805 | 0.686 | 0.119 | đúng |
| c03 | ro-ten | quần jeans nam slim fit xanh đậm size mấy vừa | Quần jeans nam slim fit xanh đậm | Quần jeans nam slim fit xanh đậm | 0.905 | 0.783 | 0.122 | đúng |
| c04 | ro-ten | chân váy bút chì ôm lấy size nào | Chân váy bút chì ôm | Chân váy bút chì ôm | 0.827 | 0.732 | 0.095 | đúng |
| c05 | ro-ten | áo khoác dù unisex có mũ size nào cho vừa | Áo khoác dù unisex có mũ | Áo khoác dù unisex có mũ | 0.875 | 0.759 | 0.115 | đúng |
| c06 | ro-ten | quần short thể thao nam khô nhanh nên lấy size gì | Quần short thể thao nam khô nhanh | Quần short thể thao nam khô nhanh | 0.853 | 0.740 | 0.112 | đúng |
| c07 | ro-ten | áo babytee cổ vuông tay ngắn size nào | Áo babytee cổ vuông tay ngắn | Áo babytee cổ vuông tay ngắn | 0.849 | 0.690 | 0.159 | đúng |
| c08 | ro-ten | quần tây nam slim fit đen mặc size nào | Quần tây nam slim fit đen | Quần tây nam slim fit đen | 0.877 | 0.753 | 0.124 | đúng |
| d01 | khong-dau | dam wrap quan midi size nao | Đầm wrap quấn midi | Đầm wrap quấn midi | 0.727 | 0.638 | 0.089 | đúng |
| d02 | khong-dau | ao thun nam co henley tay ngan lay size nao | Áo thun nam cổ henley tay ngắn | Áo thun nam cổ henley tay ngắn | 0.800 | 0.697 | 0.103 | đúng |
| d03 | khong-dau | quan kaki nam chinos mau be size gi | Quần kaki nam chinos màu be | Quần kaki nam chinos màu be | 0.860 | 0.817 | 0.043 | đúng |
| a01 | mo-ho | áo thun nam cổ tròn size nào | - | Áo thun nam cổ tròn basic | 0.772 | 0.765 | 0.007 | n/a |
| a02 | mo-ho | quần jeans ống rộng size nào | - | Quần jeans nữ ống rộng suông | 0.798 | 0.795 | 0.003 | n/a |
| a03 | mo-ho | chân váy chữ A size nào | - | Chân váy chữ A công sở | 0.808 | 0.789 | 0.019 | n/a |
| a04 | mo-ho | áo sơ mi trắng size nào | - | Áo sơ mi nam Oxford trắng tay dài | 0.758 | 0.746 | 0.012 | n/a |
| n01 | khong-co-sp | size nào thì vừa với mình | - | Áo thun unisex oversize in chữ nhỏ | 0.625 | 0.617 | 0.008 | n/a |
| n02 | khong-co-sp | áo len cổ lọ size nào | - | Đầm len dệt kim | 0.734 | 0.678 | 0.055 | n/a |

Câu có đáp án: 11, top-1 đúng: 11

## Lưới ngưỡng

- chot-dung: câu có đáp án, chốt và top-1 đúng (tốt)
- chot-sai: câu có đáp án, chốt nhưng top-1 sai (tệ nhất)
- hoi-lai: câu có đáp án nhưng bị hỏi lại (chấp nhận được, kém tiện)
- chot-nham: câu mơ hồ/không có sản phẩm mà vẫn chốt (tệ)
- hoi-dung: câu mơ hồ/không có sản phẩm và hỏi lại (tốt)

| MIN_SCORE | MIN_GAP | chot-dung | chot-sai | hoi-lai | chot-nham | hoi-dung |
|---|---|---|---|---|---|---|
| 0.60 | 0.00 | 11 | 0 | 0 | 6 | 0 |
| 0.60 | 0.01 | 11 | 0 | 0 | 3 | 3 |
| 0.60 | 0.02 | 11 | 0 | 0 | 1 | 5 |
| 0.60 | 0.03 | 11 | 0 | 0 | 1 | 5 |
| 0.60 | 0.05 | 10 | 0 | 1 | 1 | 5 |
| 0.60 | 0.08 | 10 | 0 | 1 | 0 | 6 |
| 0.65 | 0.00 | 11 | 0 | 0 | 5 | 1 |
| 0.65 | 0.01 | 11 | 0 | 0 | 3 | 3 |
| 0.65 | 0.02 | 11 | 0 | 0 | 1 | 5 |
| 0.65 | 0.03 | 11 | 0 | 0 | 1 | 5 |
| 0.65 | 0.05 | 10 | 0 | 1 | 1 | 5 |
| 0.65 | 0.08 | 10 | 0 | 1 | 0 | 6 |
| 0.70 | 0.00 | 11 | 0 | 0 | 5 | 1 |
| 0.70 | 0.01 | 11 | 0 | 0 | 3 | 3 |
| 0.70 | 0.02 | 11 | 0 | 0 | 1 | 5 |
| 0.70 | 0.03 | 11 | 0 | 0 | 1 | 5 |
| 0.70 | 0.05 | 10 | 0 | 1 | 1 | 5 |
| 0.70 | 0.08 | 10 | 0 | 1 | 0 | 6 |
| 0.75 | 0.00 | 10 | 0 | 1 | 4 | 2 |
| 0.75 | 0.01 | 10 | 0 | 1 | 2 | 4 |
| 0.75 | 0.02 | 10 | 0 | 1 | 0 | 6 |
| 0.75 | 0.03 | 10 | 0 | 1 | 0 | 6 |
| 0.75 | 0.05 | 9 | 0 | 2 | 0 | 6 |
| 0.75 | 0.08 | 9 | 0 | 2 | 0 | 6 |
| 0.80 | 0.00 | 10 | 0 | 1 | 1 | 5 |
| 0.80 | 0.01 | 10 | 0 | 1 | 1 | 5 |
| 0.80 | 0.02 | 10 | 0 | 1 | 0 | 6 |
| 0.80 | 0.03 | 10 | 0 | 1 | 0 | 6 |
| 0.80 | 0.05 | 9 | 0 | 2 | 0 | 6 |
| 0.80 | 0.08 | 9 | 0 | 2 | 0 | 6 |
