# Xóa Khung

App Android (Kotlin, Jetpack Compose) xóa khung watermark quanh ảnh. Giao diện và tài liệu viết bằng tiếng Việt.

## Sau mỗi lần sửa ứng dụng: phát hành

Chủ dự án đã yêu cầu: sửa xong phải đẩy lên GitHub để app trên máy người dùng tự cập nhật. Khi thay đổi đã chạy đúng:

```powershell
.\release.ps1 -Notes "Mô tả thay đổi, viết cho người dùng"
```

Script tự tăng phiên bản, chạy test, build APK đã ký, commit, push và tạo bản phát hành. `Notes` hiện trong màn hình cập nhật của app. Sửa mỗi README hoặc tài liệu thì chỉ cần commit và push.

## Không được làm

- Không commit `signing/`. Mất hoặc đổi khóa này thì mọi máy đã cài không cập nhật được nữa.
- Không đổi `applicationId`, và không đổi `github.repo` trong `gradle.properties`: các bản đã cài đọc cập nhật từ địa chỉ đó.
- Kho này công khai: không đưa ảnh mẫu của người dùng vào (có số điện thoại, tọa độ). Test dùng ảnh tự sinh.

## Cấu trúc

- `core/`: Kotlin thuần, test trên JVM. `FrameDetector` tìm khung, `LosslessJpeg` cắt JPEG không nén lại, `UltraHdr` cắt lớp HDR theo, `ExifPatch` sửa EXIF.
- `Library`: quét thư viện và nhớ kết quả. Sửa `FrameDetector` thì tăng `FORMAT` ở đây để máy đã cài quét lại. Một ảnh chỉ được coi là ảnh cũ khi trùng cả id lẫn thời gian sửa.
- `Saver`, `SaveService`: xóa khung hàng loạt khi app chạy nền.
- `PhotoStore`: đọc và lưu ảnh. `Updater`: OTA qua `version.json` trong GitHub Releases. `AppModel`: trạng thái.
- `ui/`: các màn hình. `ScanScreen` là lưới ảnh còn khung, `SaveOverlay` là tiến độ và kết quả lưu. `PhotoStage` là khung vẽ ảnh, hiệu ứng cắt và kéo cạnh. `Motion` là bộ chuyển động dùng chung (nhấn lún, trồi lên lần lượt, số lăn, ảnh bay giữa hai màn, đổi sáng tối), `Scene` là phong cảnh minh họa theo giờ trong ngày, `Intro` nối tiếp màn hình khởi động của hệ thống, `WelcomeScreen` là giới thiệu lần đầu.

Chuyển động phải đứng yên khi không có gì đổi: `dumpsys gfxinfo` lúc app nằm yên phải ra 0 khung hình. Đọc giá trị đang chạy trong `graphicsLayer` hoặc `Canvas`, không đọc khi dựng giao diện. `Intro` vẽ cùng nét với `ic_foreground.xml`, sửa biểu tượng thì sửa cả hai.

Test với ảnh thật trên máy: đặt biến môi trường `XK_SAMPLES` trỏ tới thư mục ảnh rồi chạy `:app:testDebugUnitTest`.

`local.properties` có `build.dir` để đưa file build ra ngoài OneDrive.
