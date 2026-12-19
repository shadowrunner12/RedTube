<div align="center">

# ▶️ ردتیوب | RedTube

**کلاینت تمیز، آزاد و حریم‌خصوصی‌محور یوتیوب برای اندروید**

ساخته‌شده با Jetpack Compose • Media3 • NewPipeExtractor — با پشتیبانی کامل از فارسی و راست‌به‌چپ

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-red.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)](#)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](#)
[![Release](https://img.shields.io/github/v/release/shadowrunner12/RedTube?color=D32F2F)](https://github.com/shadowrunner12/RedTube/releases)

🇮🇷 فارسی &nbsp;|&nbsp; [🇬🇧 English](README.en.md)

</div>

---

## 📸 تصاویر برنامه

<div align="center">
<img src="docs/screenshots/home.jpg" width="23%" alt="صفحه اصلی" />
<img src="docs/screenshots/player.jpg" width="23%" alt="پخش‌کننده" />
<img src="docs/screenshots/downloads.jpg" width="23%" alt="دانلودها" />
<img src="docs/screenshots/settings.jpg" width="23%" alt="تنظیمات" />

<sub>صفحه اصلی • پخش‌کننده و اسپانسربلاک • دانلودهای آفلاین • تنظیمات فارسی (AMOLED)</sub>
</div>

> تصاویر بالا نمونهٔ طراحی (Mockup) هستند و ممکن است با ظاهر دقیق نسخهٔ فعلی کمی تفاوت داشته باشند.

<div dir="rtl">

## ✨ ویژگی‌ها

| | |
|---|---|
| 🎨 **طراحی Material 3** | رنگ پویا (اندروید ۱۲+)، پوستهٔ روشن، تیره و مشکی خالص (AMOLED)، فونت داخلی **وزیرمتن** و مدیریت دقیق متن‌های ترکیبی فارسی/انگلیسی (BiDi) |
| 👤 **حالت مهمان** | بدون نیاز به حساب کاربری؛ اشتراک‌های محلی با RSS و ورود اشتراک‌ها از **Google Takeout** (CSV/JSON) و **NewPipe** |
| 🔐 **ورود اختیاری به گوگل** | WebView ایزوله بدون JS Bridge، ذخیرهٔ رمزنگاری‌شده با **Android Keystore (AES-256-GCM)** و پاک‌سازی کامل هنگام خروج |
| 🎬 **پخش بدون تبلیغ** | Media3 / ExoPlayer، کیفیت تا 4K، حالت فقط صدا، سرعت ۰٫۲۵x تا ۳x و قفل روی **صدای اصلی** |
| 🖐️ **کنترل‌های پیشرفته** | مینی‌پلیر، تمام‌صفحه، دو ضربه برای جلو/عقب، کشیدن برای روشنایی و صدا، پخش پس‌زمینه و PiP |
| ⏭️ **SponsorBlock** | رد شدن خودکار بخش‌های اسپانسری با جستجوی حریم‌خصوصی‌محور (پیشوند هش) و دکمهٔ «برگرداندن» |
| 👎 **Return YouTube Dislike** | نمایش تعداد دیسلایک (قابل خاموش‌کردن) |
| 📱 **شورتس و موسیقی** | صفحهٔ شورتس و حالت موسیقی (هر دو قابل مخفی‌سازی) |
| 🕶️ **حالت ناشناس** | توقف ثبت تاریخچهٔ تماشا |
| ⬇️ **دانلود آفلاین** | MP4 یا M4A با WorkManager، بدون نیاز به دسترسی گستردهٔ حافظه |

## 🔒 حریم خصوصی و امنیت

- ❌ بدون ردیاب، آنالیتیکس، تله‌متری و Remote Config
- 🔒 فقط HTTPS (`usesCleartextTraffic=false`) و `allowBackup=false`
- 🧩 حداقل مجوزها: `INTERNET`، `POST_NOTIFICATIONS`، `FOREGROUND_SERVICE`
- 🌐 تنها سرورهای مرتبط: یوتیوب/گوگل، SponsorBlock (اختیاری) و Return YouTube Dislike (اختیاری)

## 🛠️ فناوری‌ها

Kotlin • Jetpack Compose (Material 3) • Media3 ExoPlayer • NewPipeExtractor • Room • DataStore • WorkManager • OkHttp • Coil 3 • kotlinx.serialization

## 🚀 ساخت و اجرا

**پیش‌نیاز:** JDK 17+ و Android SDK 35 (`minSdk = 26`)

```bash
# نسخهٔ دیباگ + تست‌های واحد
./gradlew assembleDebug testDebugUnitTest

# نسخهٔ انتشار (R8)
./gradlew assembleRelease
```

خروجی دیباگ: `app/build/outputs/apk/debug/app-debug.apk`
برای امضای نسخهٔ انتشار، `signing.properties.example` را به `signing.properties` کپی و مقادیر keystore را وارد کنید.

### 🏷️ مدیریت نسخه و انتشار خودکار

```bash
python3 scripts/version_manager.py show        # نمایش نسخه
python3 scripts/version_manager.py bump patch  # 1.1.4 → 1.1.5
python3 scripts/version_manager.py bump minor  # 1.1.4 → 1.2.0
python3 scripts/version_manager.py set 1.3.0   # تنظیم دستی
```

برای ساخت و انتشار APK در GitHub: یا ورک‌فلوی **Build & Release Version** را از تب **Actions** اجرا کنید، یا مقدار `VERSION_NAME` را در `version.properties` روی شاخهٔ `main` تغییر دهید.

## 📚 مستندات بیشتر

- [DECISIONS.md](DECISIONS.md) — تصمیم‌های معماری و تاریخچهٔ تغییرات
- [MANUAL_TEST_CHECKLIST.md](MANUAL_TEST_CHECKLIST.md) — چک‌لیست تست دستی

## ⚖️ مجوز و نکتهٔ حقوقی

ردتیوب پروژه‌ای مستقل و متن‌باز تحت [GNU GPL v3.0](LICENSE) است و هیچ وابستگی یا تأییدیه‌ای از Google LLC یا YouTube ندارد. مسئولیت رعایت قوانین و شرایط استفادهٔ محل زندگی بر عهدهٔ کاربر است.

</div>

<div align="center">

⭐ اگر پروژه برایتان مفید بود، ستاره بدهید!

</div>
