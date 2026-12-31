# Xóa Khung

Ứng dụng Android và iPhone xóa khung watermark mà camera OPPO, Xiaomi, HUAWEI, HONOR, vivo… gắn quanh ảnh, trả lại đúng tấm ảnh gốc bên trong.

<img src="docs/home.png" width="260" alt="Màn hình chính của ứng dụng">

## Tải về

### Android

Vào [bản phát hành mới nhất](../../releases/latest), tải file `XoaKhung-x.y.z.apk` rồi mở để cài. Cần Android 10 trở lên.

Lần đầu cài, máy sẽ hỏi quyền cài ứng dụng từ trình duyệt, và Play Protect có thể đề nghị quét ứng dụng. Sau đó ứng dụng tự cập nhật khi có bản mới.

### iPhone

Cần iOS 18 trở lên và một máy tính. App không nằm trên App Store nên phải cài bằng [Sideloadly](https://sideloadly.io):

1. Tải file `XoaKhung-x.y.z.ipa` ở [bản phát hành mới nhất](../../releases/latest) về máy tính.
2. Cắm iPhone vào máy tính, mở Sideloadly, kéo file IPA vào, nhập Apple ID của bạn rồi bấm Start.
3. Trên iPhone: vào Cài đặt > Cài đặt chung > VPN & Quản lý thiết bị, bấm tin cậy Apple ID vừa dùng. Vào Quyền riêng tư & Bảo mật, bật Chế độ nhà phát triển.

Apple ID miễn phí thì app chạy được 7 ngày, sau đó cắm máy và cài đè lại; ảnh và cài đặt vẫn còn. Có bản mới thì app báo ngay trang chủ, iPhone không cho app tự cài.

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

Bản iPhone có thêm hành động "Xóa khung ảnh" cho app Phím tắt. Trong lưới ảnh, vuốt ngang để chọn cả dải và chụm hai ngón để đổi cỡ; khi chỉnh tay kéo được cả góc, hoàn tác và làm lại được. Danh sách đủ các cử chỉ nằm trong Cài đặt > Thao tác vuốt chạm.

## Quyền cần cấp trên Android

- **Ảnh**: chỉ hỏi khi bạn dùng tính năng quét thư viện. Không cấp thì vẫn chọn từng ảnh được.
- **Vị trí trong ảnh**: hỏi cùng quyền ảnh, để giữ lại tọa độ chụp trong ảnh đã xóa khung.
- **Thông báo**: hiện tiến độ khi xóa hàng loạt.
- **Cài ứng dụng**: để tự cập nhật.

## Giới hạn

- Chỉ xóa khung nằm ngoài ảnh. Chữ in đè lên ảnh thì không xóa.
- Ảnh quá tối hoặc chỉ có một màu có thể bị bỏ sót. App không chắc thì để bạn xem lại chứ không tự cắt hàng loạt.
- Chọn ảnh bằng bộ chọn của Android thì hệ thống tự bỏ tọa độ GPS. Quét thư viện thì tọa độ được giữ.
- iPhone: iOS 26 trở lên cho xóa hàng loạt chạy tiếp khi rời app; đời cũ hơn chỉ chạy thêm khoảng nửa phút rồi chờ bạn mở lại. Ảnh HEIC có HDR lưu ra PNG thì mất lớp HDR, app báo rõ trước khi mời xóa bản gốc.
- Ảnh Ultra HDR vẫn giữ lớp HDR, trừ khi phải cắt lẹm thêm hơn 2% một cạnh. Đoạn video của ảnh động bị bỏ, bản gốc vẫn còn.

## Tự build

Cần JDK 21 và Android SDK.

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Bản iPhone phải build trên máy Mac có Xcode, JDK 21 và xcodegen: `bash ios/build.sh ipa`. Kho này tự build bằng GitHub Actions mỗi khi phát hành.

Phông chữ Newsreader và Be Vietnam Pro (bản Android) dùng theo giấy phép SIL OFL, xem thư mục `licenses`.
