\# Load test đồng thời và kiểm tra mất một instance



\## Môi trường

\- 2 backend (`backend-a` cổng 8080, `backend-b` cổng 8081) và 1 Postgres, chạy bằng Docker Compose (`compose.yaml` + `compose.multi-instance.yaml`) trên một máy.

\- `FITORA\_RUN\_CAPACITY=10` mỗi backend.

\- Chưa có nginx: script tự gửi luân phiên vào hai cổng.



\## Kịch bản

Script `scripts/loadtest-concurrent.ps1`: 20 luồng song song, mỗi luồng là một user riêng (tự đăng ký), gửi 10 tin chat tuần tự, luân phiên hai backend. Tổng 200 request mỗi lần chạy.



\## Kết quả



| Lần | Số câu khác nhau (`-Distinct`) | 200 | 503 | Nguồn 503 | p50 | p95 | p99 |

|---|---|---|---|---|---|---|---|

| 1 | 10 | 198 | 2 | chưa xác định | 133 ms | 261 ms | 1005 ms |

| 2 | 200 (thực tế 29, do lỗi công thức) | 173 | 27 | chưa xác định | 182 ms | 345 ms | 690 ms |

| 3 | 200 (đã sửa công thức) | 192 | 8 | `RUN\_OVERLOADED` (8/8) | 131 ms | 262 ms | 407 ms |



Độ trễ chỉ tính trên các request trả 200.



\## Nhận xét

\- Cả 3 lần p95 đều thấp hơn mục tiêu 2000 ms của charter. Nhưng p95 phải đọc cùng tỉ lệ lỗi.

\- Tỉ lệ 503 dao động từ 1% đến 13,5% giữa các lần chạy, chưa rõ lý do dao động.

\- Lần 3 xác nhận 503 là `RUN\_OVERLOADED`: 20 luồng đồng thời đúng bằng tổng capacity (2 x 10), nên việc từ chối có kiểm soát là dự kiến. Lần 1 và 2 chưa đọc được body lỗi, nhiều khả năng cùng nguyên nhân nhưng chưa có bằng chứng.

\- Script không retry khi gặp 503.

\- Thông lượng khoảng 4 rps do kịch bản (mỗi luồng gửi tuần tự), không phải giới hạn của hệ thống.

\- Lần 3 chưa phải cache nguội hoàn toàn (chưa đo cache hit).



\## Kiểm tra mất một instance

Script `scripts/failover-check.ps1`, 10 request tuần tự mỗi cổng:



| Trạng thái | backend-a | backend-b |

|---|---|---|

| Dừng `backend-b` | 10/10 thành công | 0/10 (đã tắt) |

| Bật lại `backend-b` (healthy sau khoảng 45 giây) | 10/10 | 10/10 |



Phạm vi: chứng minh instance còn lại vẫn phục vụ khi một instance chết, và instance đó gia nhập lại được. Không chứng minh failover tự động (chưa có nginx, client phải tự chuyển cổng) và chưa thử trong lúc đang chịu tải.



\## Hạn chế

\- Một máy, một Postgres, nên không đo được hành vi qua mạng thật.

\- Số lần chạy ít (3 lần), chưa có thống kê độ tin cậy.

\- Chưa dùng k6/JMeter, chưa đo tải kéo dài.

