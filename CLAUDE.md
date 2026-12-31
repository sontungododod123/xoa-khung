# Xóa Khung

App Android (Kotlin, Jetpack Compose) và iPhone (SwiftUI, thư mục `ios/`) xóa khung watermark quanh ảnh. Giao diện và tài liệu viết bằng tiếng Việt.

## Sau mỗi lần sửa ứng dụng: phát hành

Chủ dự án đã yêu cầu: sửa xong phải đẩy lên GitHub để app trên máy người dùng tự cập nhật. Khi thay đổi đã chạy đúng:

```powershell
.\release.ps1 -Notes "Mô tả thay đổi, viết cho người dùng"
```

Chỉ sửa trong `ios/` thì thêm `-iPhone`: bản mới mang theo nguyên APK và thông tin Android đang phát hành, nên máy Android không bị bắt cập nhật; app iPhone đọc mục `ios` trong `version.json`.

Script tự tăng phiên bản, chạy test, build APK đã ký, commit, push và tạo bản phát hành. `Notes` hiện trong màn hình cập nhật của app. Bản phát hành vừa công khai thì `.github/workflows/ios.yml` tự test, dựng IPA cùng số phiên bản và gắn vào chính bản đó (khoảng 20 phút); xem kết quả bằng `gh run list`. Sửa mỗi README hoặc tài liệu thì chỉ cần commit và push.

## Không được làm

- Không commit `signing/`. Mất hoặc đổi khóa này thì mọi máy đã cài không cập nhật được nữa.
- Không đổi `applicationId`, và không đổi `github.repo` trong `gradle.properties`: các bản đã cài đọc cập nhật từ địa chỉ đó.
- Không tự tạo bản phát hành cho iPhone ngoài `release.ps1 -iPhone`: app Android đọc `releases/latest/download/version.json`, bản mới nhất mà thiếu file này thì hỏng cập nhật.
- Kho này công khai: không đưa ảnh mẫu của người dùng vào (có số điện thoại, tọa độ). Test dùng ảnh tự sinh.

## Cấu trúc

- `core/`: Kotlin thuần, dùng chung cho cả iPhone nên không được dùng lớp của Java hay Android. Test trên JVM. `FrameDetector` tìm khung, `LosslessJpeg` cắt JPEG không nén lại, `UltraHdr` cắt lớp HDR theo, `ExifPatch` sửa EXIF.
- `Library`: quét thư viện và nhớ kết quả. Sửa `FrameDetector` thì tăng `FORMAT` ở đây để máy đã cài quét lại. Một ảnh chỉ được coi là ảnh cũ khi trùng cả id lẫn thời gian sửa.
- `Saver`, `SaveService`: xóa khung hàng loạt khi app chạy nền.
- `PhotoStore`: đọc và lưu ảnh. `Updater`: OTA qua `version.json` trong GitHub Releases. `AppModel`: trạng thái.
- `ui/`: các màn hình. `ScanScreen` là lưới ảnh còn khung, `SaveOverlay` là tiến độ và kết quả lưu. `PhotoStage` là khung vẽ ảnh, hiệu ứng cắt và kéo cạnh. `Motion` là bộ chuyển động dùng chung (nhấn lún, trồi lên lần lượt, số lăn, ảnh bay giữa hai màn, đổi sáng tối), `Scene` là phong cảnh minh họa theo giờ trong ngày, `Intro` nối tiếp màn hình khởi động của hệ thống, `WelcomeScreen` là giới thiệu lần đầu.

### iPhone (`ios/`)

- `Core/`: Gradle riêng, biên dịch chính thư mục `core/` ở trên thành thư viện `XoaKhungCore`; `Bridge.kt` là cửa cho Swift gọi. `golden.txt` là kết quả chuẩn: đổi `FrameDetector` hay `LosslessJpeg` thì ghi lại bằng `XK_RECORD=1 ./gradlew -p ios/Core jvmTest`, và tăng `format` trong `Library.swift` cùng lúc với `FORMAT` của Android.
- `App/`: `Pixels` đọc và xoay ảnh, `Photo` là một ảnh đã mở và `PhotoLibrary` làm việc với app Ảnh, `Library` và `Saver` như bản Android, `Model` là trạng thái. `Motion` có `Film`, thứ diễn mọi cảnh rồi dừng hẳn, và `Pull`, thẻ kéo theo ngón tay. Cử chỉ phải tranh với cuộn hay vuốt về (`Sweep`, `TouchPad`) thì dùng bộ nhận của UIKit. Thêm cử chỉ thì thêm vào `TipsView`.
- Máy Windows không build được. Đẩy lên nhánh `iphone` để GitHub chạy test trên máy ảo; ảnh chụp từng màn hình nằm trong artifact `test`. `project.yml` sinh ra dự án Xcode, không commit `.xcodeproj`.
- `LaunchMark` trong Assets phải trùng nét với khung hình đầu của `Intro.swift`.

Chuyển động phải đứng yên khi không có gì đổi: `dumpsys gfxinfo` lúc app nằm yên phải ra 0 khung hình. Đọc giá trị đang chạy trong `graphicsLayer` hoặc `Canvas`, không đọc khi dựng giao diện. `Intro` vẽ cùng nét với `ic_foreground.xml`, sửa biểu tượng thì sửa cả hai.

Test với ảnh thật trên máy: đặt biến môi trường `XK_SAMPLES` trỏ tới thư mục ảnh rồi chạy `:app:testDebugUnitTest`.

`local.properties` có `build.dir` để đưa file build ra ngoài OneDrive.
