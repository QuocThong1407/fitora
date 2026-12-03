# Tham khảo các kiến trúc AI Agent

Ngày khảo sát: 03/12/2026. Nguồn: [all-agentic-architectures](https://github.com/FareedKhan-dev/all-agentic-architectures). Đây là tài liệu nghiên cứu và đề xuất, không phải quyết định kiến trúc đã được phê duyệt. Nội dung nguồn được xem trên nhánh `main` và có thể thay đổi.

Repository cung cấp các ví dụ pattern bằng Python và LangGraph. FITORA là modular monolith Java; tham khảo ý tưởng và đánh giá theo yêu cầu của FITORA, không mặc định đưa framework hoặc dịch vụ mới vào hệ thống.

## Hướng đáng khảo sát

1. **Tool use:** thống nhất contract đầu vào/đầu ra cho tool tìm sản phẩm cùng người phụ trách Fashion. Core quản lý registry và thực thi; Fashion cung cấp tool và quy tắc nghiệp vụ; Bootstrap đăng ký; Infrastructure thực hiện các adapter cần thiết. Kiểm tra quyền agent, validate tham số, giới hạn số lần gọi và xử lý lỗi trước khi thực thi. Số lượng và thời hạn cụ thể cần thiết kế khi triển khai.
2. **ReAct có giới hạn:** sau khi có tool runtime, cân nhắc vòng model đề xuất hành động → backend kiểm tra và thực thi → model nhận kết quả → trả lời hoặc tiếp tục. Cần giới hạn bước, deadline và quy định khi lỗi; không cho model tự cấp quyền. Đây là đề xuất, chưa phải hành vi hiện tại. Xem [ví dụ ReAct](https://github.com/FareedKhan-dev/all-agentic-architectures/blob/main/notebooks/03_react.ipynb).
3. **Định tuyến và phối hợp agent:** FITORA hiện định tuyến theo intent tới một agent. Mô hình supervisor và nhiều specialist là một hướng tham khảo khi có yêu cầu phối hợp thực sự; chưa cần thêm supervisor chỉ vì có nhiều agent. Xem [ví dụ multi-agent](https://github.com/FareedKhan-dev/all-agentic-architectures/blob/main/notebooks/05_multi_agent.ipynb).
4. **Kết quả có cấu trúc và quy tắc xác định:** tham khảo [deterministic picker](https://github.com/FareedKhan-dev/all-agentic-architectures/blob/main/docs/tutorials/deterministic-picker.md): model đề xuất các thuộc tính có cấu trúc, code kiểm tra và áp dụng quy tắc. Thuộc tính do model suy ra vẫn có thể sai; giá và tồn kho phải dựa trên dữ liệu sản phẩm thực tế, không dựa trên suy đoán của model.
5. **Đánh giá riêng cho FITORA:** tạo các tình huống định tuyến, tool hợp lệ/không hợp lệ, quyền truy cập, lọc sản phẩm, lỗi và giới hạn chạy; đo độ đúng, thời gian, số lần gọi model/tool và chi phí khi có điều kiện. Kiểm thử mock và Gemini thật phục vụ các mục đích khác nhau. [Benchmark của nguồn](https://github.com/FareedKhan-dev/all-agentic-architectures/blob/main/docs/benchmarks.md) chỉ có 42 lượt thử trên 36 kiến trúc và 17 loại bài toán, nhiều kiến trúc có một lượt; không đủ kết luận kiến trúc nào tốt nhất cho FITORA.

Các pattern như reflection, lập kế hoạch nhiều bước, debate, GraphRAG và bộ nhớ dài hạn chỉ nên xem xét khi có use case và kết quả đánh giá chứng minh lợi ích so với độ phức tạp, chi phí và độ trễ. Stylist hiện đã có truy xuất vector nguyên mẫu; việc dùng nó cần được đối chiếu với phạm vi lọc sản phẩm đã chốt.

## Giới hạn khảo sát

Đã đọc tài liệu nguồn và đối chiếu với trạng thái, kiến trúc FITORA; chưa cài, chạy hoặc benchmark repository bên ngoài. Cần xác minh API, bảo mật và tính phù hợp của từng ví dụ trước khi sử dụng trong thiết kế cụ thể.
