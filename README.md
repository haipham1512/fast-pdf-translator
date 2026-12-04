# Fast PDF Translator v1.3

Ứng dụng Android dịch PDF offline (ML Kit).

## Tính năng mới (v1.3) – overlay giống Screen Translate
- OCR theo **khối/đoạn văn**, dịch cả đoạn (có ngữ cảnh) thay vì từng dòng lẻ
- Có mạng: Google Translate online, gộp nhiều đoạn / 1 request; mất mạng hoặc lỗi: tự chuyển ML Kit offline
- Bản dịch tự xuống dòng trong đúng khung chữ gốc, **cỡ chữ tự co vừa khung**
- Nền tối bán trong suốt **ôm từng dòng**, bo góc, chữ trắng; chỉnh độ đậm nền + cỡ chữ trong Settings

## Tính năng v1.2
- **Zoom** (pinch) và **giữ nguyên mức zoom** khi chuyển trang
- **Settings**: chọn ngôn ngữ nguồn/đích, bật/tắt OCR, chế độ Overlay, cỡ chữ
- Bản dịch hiện dạng **overlay panel** (bán trong suốt)
- Hỗ trợ nhiều ngôn ngữ (EN, VI, ZH, JA, KO, FR, DE, ES, RU, TH)

## Build APK
Push lên `main` → vào tab **Actions** → tải artifact `app-debug-apk`
