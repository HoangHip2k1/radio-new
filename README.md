# VOV Giao thông+ — Modern Radio

Ứng dụng Android nghe radio giao thông, tra cứu lịch phát, truy cập nội dung VOV và quản lý nội dung offline. Repository này sử dụng hệ thống giao diện độc lập với bố cục, điều hướng và phân cấp thông tin được thiết kế lại.

## Trải nghiệm điều hướng

Thanh điều hướng chính gồm 5 khu vực:

- **Radio:** nghe trực tiếp 4 kênh theo khu vực.
- **Lịch:** tra cứu lịch phát, chọn ngày/khu vực, nghe thử hoặc tải nội dung phát lại.
- **VOV:** duyệt VOV Nghe & xem lại; nhận diện MP4/M3U8 công khai để tải nền.
- **Tải:** theo dõi hàng đợi, nội dung offline, tiến độ và dung lượng.
- **Thêm:** tài khoản VOV Media, kho tệp, sao lưu/khôi phục và nhật ký hoạt động.

Trình phát mini nằm cố định phía trên thanh điều hướng, hỗ trợ điều khiển phát, tua và hẹn giờ tắt. Ứng dụng có giao diện sáng/tối.

## Chức năng

- 4 kênh radio trực tiếp: Hà Nội, TP.HCM, Mekong và Duyên Hải.
- Lịch phát theo khu vực/ngày, link phát lại, nghe thử và tải xuống.
- Trình duyệt VOV Nghe & xem lại, nhận diện nội dung MP4/M3U8 và tải nền.
- Hàng đợi tải công khai: tiến độ, tạm dừng, tiếp tục, hủy và thử lại.
- VOV Media offline bằng Media3; nghe offline và xuất M4A.
- Nhật ký sự kiện tải xuống và quản lý dung lượng.
- Kho tệp: mở, chia sẻ, xóa, xuất backup ZIP và khôi phục dữ liệu.
- Đăng nhập VOV Media trong WebView, quản lý cookie phiên.
- Phát nền, điều khiển media, hẹn giờ tắt và chế độ sáng/tối.

## Build APK

1. Mở tab **Actions**.
2. Chọn workflow **Build VOV Giao Thong APK**.
3. Chạy workflow hoặc push commit lên nhánh `main`.
4. Khi workflow thành công, tải artifact **VOV-GT-Android-APK**.

Build dùng JDK 17, Android SDK 36 và Gradle 8.13. APK debug phù hợp thử nghiệm/cài cá nhân; phát hành chính thức cần cấu hình release signing.

## Công nghệ

Kotlin, Jetpack Compose Material 3, AndroidX Media3, OkHttp và AndroidX Core.

**Lưu ý:** Ứng dụng độc lập, không tuyên bố là ứng dụng chính thức của VOV. Chỉ tải nội dung khi có quyền truy cập và lưu trữ phù hợp; ứng dụng không bypass DRM hoặc cơ chế xác thực.


## Bảng màu giao diện

- Màu chủ đạo: xanh ngọc VOV (#167C80), điểm nhấn cyan (#72E1D1) và xanh navy (#102437).
- Light theme: nền xanh xám rất nhạt, bề mặt trắng và chữ xanh than.
- Dark theme: nền navy đậm, bề mặt xanh navy và chữ sáng.
- Giữ nguyên bố cục, kích thước và các tinh chỉnh UX; chỉ khôi phục bảng màu.
