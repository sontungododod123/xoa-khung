# Xóa Khung

Ứng dụng Android xóa khung watermark mà camera OPPO, Xiaomi, HUAWEI, HONOR, vivo… gắn quanh ảnh, trả lại đúng tấm ảnh gốc bên trong.

<img src="docs/home.png" width="260" alt="Màn hình chính của ứng dụng">

## Tải về

Vào [bản phát hành mới nhất](../../releases/latest), tải file `XoaKhung-x.y.z.apk` rồi mở để cài. Cần Android 10 trở lên.

Lần đầu cài, máy sẽ hỏi quyền cài ứng dụng từ trình duyệt, và Play Protect có thể đề nghị quét ứng dụng. Sau đó ứng dụng tự cập nhật khi có bản mới.

## Làm được gì

- Quét cả thư viện để tìm ảnh còn khung, rồi xóa hàng loạt khi app chạy nền. Có thanh tiến độ và dừng được giữa chừng.
- Tự tìm khung: thanh dưới đáy, khung bọc bốn phía, nền trơn, nền mờ, góc bo tròn, khung cuộn phim.
- Giữ chất lượng gốc: ảnh JPEG được cắt thẳng trên dữ liệu nén, không nén lại. Các định dạng khác lưu PNG đủ từng điểm ảnh.
- Tự chọn tối đa 50 ảnh một lượt để xem trước từng tấm, hoặc nhận ảnh từ nút Chia sẻ của ứng dụng khác.
- Giữ ngày chụp nên ảnh sạch nằm đúng chỗ trong thư viện. Bản gốc luôn còn nguyên; muốn dọn thì app đề nghị chuyển vào thùng rác và Android hỏi lại bạn.
- Chỉnh tay bằng cách kéo cạnh, có kính lúp và tự hút vào ranh giới; bấm + / − để dịch từng pixel.
- Nhấn giữ ảnh để so với bản gốc, chụm hai ngón để phóng to.
- Tùy chọn xóa vị trí chụp, thời gian và tên máy khỏi ảnh lưu ra.
- Giao diện sáng và tối, phong cảnh trang chủ đổi theo giờ trong ngày. Máy đã tắt hiệu ứng động thì app cũng đứng yên theo.
- Mọi xử lý diễn ra trên máy. Ứng dụng chỉ dùng mạng để kiểm tra và tải bản mới từ trang này.

## Quyền cần cấp

- **Ảnh**: chỉ hỏi khi bạn dùng tính năng quét thư viện. Không cấp thì vẫn chọn từng ảnh được.
- **Vị trí trong ảnh**: hỏi cùng quyền ảnh, để giữ lại tọa độ chụp trong ảnh đã xóa khung.
- **Thông báo**: hiện tiến độ khi xóa hàng loạt.
- **Cài ứng dụng**: để tự cập nhật.

## Giới hạn

- Chỉ xóa khung nằm ngoài ảnh. Chữ in đè lên ảnh thì không xóa.
- Ảnh quá tối hoặc chỉ có một màu có thể bị bỏ sót. App không chắc thì để bạn xem lại chứ không tự cắt hàng loạt.
- Chọn ảnh bằng bộ chọn của Android thì hệ thống tự bỏ tọa độ GPS. Quét thư viện thì tọa độ được giữ.
- Ảnh Ultra HDR vẫn giữ lớp HDR, trừ khi phải cắt lẹm thêm hơn 2% một cạnh. Đoạn video của ảnh động bị bỏ, bản gốc vẫn còn.

## Tự build

Cần JDK 21 và Android SDK.

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Phông chữ Newsreader và Be Vietnam Pro dùng theo giấy phép SIL OFL, xem thư mục `licenses`.
