# انتشار امن نسخه اندروید

این پروژه فقط APK امضاشدهٔ Release را پس از تأیید کلید خصوصی منتشر می‌کند. کلید خصوصی و گذرواژه‌ها هرگز در Git، فایل‌های Kotlin، Gradle یا Artifactهای مخزن ذخیره نمی‌شوند.

## رازهای لازم در GitHub

در Settings → Secrets and variables → Actions → New repository secret چهار راز زیر را بساز:

| نام Secret | محتوا |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | محتوای Base64 فایل keystore |
| `ANDROID_KEYSTORE_PASSWORD` | گذرواژه keystore |
| `ANDROID_KEY_ALIAS` | alias کلید امضا |
| `ANDROID_KEY_PASSWORD` | گذرواژه کلید خصوصی |

## ساخت کلید امضای دائمی

این فرمان را روی رایانهٔ شخصی اجرا کن؛ گذرواژه‌ها را در محیط محلی و امن وارد کن. فایل keystore را در دو محل آفلاین و رمزگذاری‌شده پشتیبان بگیر.

```bash
keytool -genkeypair -v -keystore my-growth-world-release.jks -storetype JKS -alias my-growth-world -keyalg RSA -keysize 4096 -validity 10000
```

برای ساخت مقدار Base64 در Linux:

```bash
base64 -w 0 my-growth-world-release.jks
```

خروجی Base64 را فقط در Secret به نام `ANDROID_KEYSTORE_BASE64` قرار بده. خود فایل `.jks` و رشتهٔ Base64 را به مخزن، Issue، پیام یا چت عمومی ارسال نکن.

در Windows PowerShell مقدار Base64 با این دستور به دست می‌آید:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('my-growth-world-release.jks'))
```

## انتشار

Workflow فایل `.github/workflows/android-release.yml` فقط با Push یک Tag نسخه مانند `v1.22.0` اجرا می‌شود. شمارهٔ Tag باید دقیقاً با `versionName` در `app/build.gradle.kts` برابر باشد.

در هر اجرا:

1. وجود هر چهار Secret بررسی می‌شود.
2. keystore در فضای موقت runner ساخته و alias آن با `keytool` اعتبارسنجی می‌شود.
3. تست‌های واحد، APK و AAB امضاشده و Android Lint اجرا می‌شوند.
4. امضای APK با `apksigner` و امضای AAB با `jarsigner` بررسی می‌شود.
5. APK و AAB به‌عنوان Artifact ذخیره و GitHub Release ساخته می‌شود.

اگر هر Secret موجود نباشد یا Tag با نسخهٔ برنامه برابر نباشد، انتشار متوقف می‌شود؛ APK بدون امضا به‌عنوان Release منتشر نخواهد شد.

## انتقال از نسخهٔ Debug

کلید Debug که GitHub Actions به‌صورت خودکار تولید می‌کند با کلید Release دائمی یکسان نیست. برای اولین نصب Release روی گوشی‌ای که نسخهٔ Debug را دارد، ابتدا از داخل برنامه پشتیبان رمزگذاری‌شده بگیر، سپس نسخهٔ Debug را حذف کن، Release را نصب کن و پشتیبان را بازیابی کن. پس از آن، همهٔ Releaseهای امضاشده با همین keystore می‌توانند به‌صورت به‌روزرسانی نصب شوند.

## حفاظت و بازیابی

- keystore را در دو محل آفلاین و امن نگه دار؛ از دست رفتن آن مانع امضای به‌روزرسانی سازگار برای نصب‌های قبلی می‌شود.
- گذرواژه‌ها را با گذرواژهٔ ورود والدین یا گذرواژهٔ پشتیبان برنامه یکی انتخاب نکن.
- در صورت افشای keystore، انتشار را متوقف کن؛ چرخش کلید امضا برای نصب‌های موجود موضوعی جداگانه و پرریسک است.
- APK امضاشده همچنان باید روی Galaxy A12 واقعی نصب و آزمون شود؛ CI جای آزمون دستگاه فیزیکی را نمی‌گیرد.
