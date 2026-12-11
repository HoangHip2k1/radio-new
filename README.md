# VOV Giao thông+ — Modern UI Edition

Bản Android độc lập được triển khai trong repository `radio-new`, sử dụng mã nguồn chức năng từ nhánh `fix/audio-cleaner-mp3-compact-timeline-20261201` của [vov-giao-thong-audio](https://github.com/HoangHip2k1/vov-giao-thong-audio/tree/fix/audio-cleaner-mp3-compact-timeline-20261201).

Repository nguồn được giữ nguyên. Repository này tập trung làm mới toàn diện giao diện Jetpack Compose Material 3; các luồng phát, tải, đăng nhập, xử lý âm thanh, lưu trữ và sao lưu được giữ lại.

## Điều hướng

Thanh điều hướng chính gồm 5 mục: **Nghe**, **Lịch**, **VOV**, **Tải**, **Thêm**. Mục **Thêm** mở các màn hình tiện ích:

- Nhật ký hoạt động
- Tài khoản VOV Media
- Audio Cleaner
- Kho tệp & Sao lưu

Các màn hình đã mở được giữ trạng thái khi chuyển mục. Mini player tiếp tục hoạt động độc lập với điều hướng.

## Tính năng được giữ lại

- 4 kênh radio trực tiếp: Hà Nội, TP.HCM, Mekong và Duyên Hải.
- Lịch phát, tạo/copy link replay, nghe thử và tải chương trình.
- Trình duyệt VOV Nghe & xem lại, nhận diện nội dung MP4/M3U8 và tải nền.
- Hàng đợi tải công khai, tiến độ, tạm dừng, tiếp tục, hủy và thử lại.
- VOV Media offline bằng Media3, nghe offline và xuất M4A.
- Nhật ký sự kiện tải xuống và quản lý dung lượng.
- Audio Cleaner chạy AI trên thiết bị, chỉnh timeline, nghe thử và xuất MP3.
- Kho tệp, chia sẻ/xóa file, xuất backup ZIP và khôi phục dữ liệu.
- Đăng nhập VOV Media trong WebView, quản lý cookie phiên.
- Trình phát nền, điều khiển media, hẹn giờ tắt và chế độ sáng/tối.

## Build APK

1. Mở tab **Actions**.
2. Chọn workflow **Build VOVGT Android APK**.
3. Chạy workflow hoặc push commit lên nhánh `main`.
4. Khi workflow thành công, tải artifact **VOV-GT-Android-APK**.

Build dùng JDK 17, Android SDK 36 và Gradle 8.13. APK debug phù hợp thử nghiệm/cài cá nhân; phát hành chính thức cần cấu hình release signing.

## Công nghệ

Kotlin, Jetpack Compose Material 3, AndroidX Media3, WorkManager, TensorFlow Lite/YAMNet, LAME MP3 encoder và OkHttp.

**Lưu ý:** Ứng dụng độc lập, không tuyên bố là ứng dụng chính thức của VOV. Chỉ tải nội dung khi có quyền truy cập và lưu trữ phù hợp; ứng dụng không bypass DRM hoặc cơ chế xác thực.
