# الخلفية الحية بالفيديو — VideoWallpaper

**خلفيتان حيتان منفصلتان تمامًا: فيديو أو صورة لشاشة الرئيسية، وأخرى لشاشة القفل**
**Two fully separate live wallpapers: a video or image for Home, another for Lock**

كل شاشة مستقلة حرفيًا: وسائطها وإعداداتها وصوتها وتجميدها، ولا يوجد خيار
«نفس الرئيسية». الواجهة عربية بثلاثة تبويبات فقط: الرئيسية | القفل |
الثيمات. لا إنترنت ولا إعلانات ولا تتبع.

Each screen is literally independent: its own media, settings, sound and
freeze state, with no "same as Home" link. The Arabic UI has just three
tabs: Home | Lock | Themes. No internet, no ads, no tracking.

## المزايا / Features

- **فيديو بصوت أو صورة أو قائمة مزيج** لكل شاشة، حتى لو معرض هاتفك لا
  يدعم تعيين الفيديو كخلفية. صوت الرئيسية مفعّل افتراضيًا وصوت القفل
  مطفأ، وينقطع الصوت فورًا عند القفل أو دخول تطبيق أو إطفاء الشاشة.
- **Video with sound, an image, or a mixed playlist** per screen, even if
  your gallery cannot set video as wallpaper. Home sound is on by default,
  Lock sound off, and sound cuts immediately on lock, entering an app, or
  screen-off.
- **أوضاع عرض وتأثيرات لكل شاشة**: ملء/احتواء/تمديد/حجم أصلي متمركز فوق
  نسخة ضبابية، 8 فلاتر، سطوع/تباين/تشبع، شفافية زجاج متحركة، سرعة
  وتبديل تلقائي.
- **Display modes and effects per screen**: fill/fit/stretch/original size
  centered over a blurred copy, 8 filters, brightness/contrast/saturation,
  animated glass transparency, speed and auto-switching.
- **تجميد بالضغط المطوّل** على الخلفية (1.5 ثانية بإصبع أو 0.8
  بإصبعين) واستئناف من نفس الإطار؛ اللمسات العادية لا تفعل شيئًا.
- **Long-press freeze** on the wallpaper (1.5s one finger, 0.8s two
  fingers) and resume from the same frame; ordinary touches do nothing.
- **ثيمات اختيارية فوق النظام** (كلها مطفأة افتراضيًا): زر عائم قابل
  للتخصيص يفتح لوحة تحكم ببلاطات ومنزلقي سطوع وصوت حقيقيين وإشعاراتك
  كبطاقات، وشريط حالة وساعة قفل بالثيم.
- **Optional themes over the system** (all off by default): a customizable
  floating button opening a control panel with tiles, real brightness and
  volume sliders and your notifications as cards, plus a themed status bar
  and lock clock.

بصراحة: لا تطبيق عادي يعدّل ثيم النظام نفسه (يحتاج روت أو محرك ثيمات
الشركة)؛ الثيمات هنا تُرسم فوق النظام. بعض البلاطات تفتح لوحات النظام
الرسمية لأن التبديل المباشر محظور على التطبيقات، والعائمات قد لا تظهر
على شاشة القفل في بعض الهواتف.

Honestly: no ordinary app can change the system theme itself (that needs
root or the OEM theme engine); these themes are drawn over the system.
Some tiles open the official system panels because direct toggling is
blocked for apps, and overlays may not show on the lock screen on some
phones.

## كيف تعمل الخلفيتان؟ / How the two screens work

أندرويد لا يفرّق لخدمة الخلفية بين القفل والرئيسية، فتُعيَّن خدمة واحدة
على الشاشتين معًا وتبدّل المحتوى حسب حالة القفل. عند أول تعيين اختر
«الشاشتان معًا» إن ظهر الخيار؛ بعدها تنطبق التغييرات تلقائيًا.

Android does not tell a wallpaper service which screen it is on, so one
service is set on both screens and switches content by lock state. On
first set, choose "both screens" if offered; changes then apply
automatically.

## الخصوصية والصلاحيات / Privacy and permissions

- لا صلاحية إنترنت إطلاقًا؛ وسائطك وإعداداتك على هاتفك فقط.
- No internet permission at all; your media and settings stay on your phone.
- `SET_WALLPAPER`: إعادة ضبط الخلفية عند طلبك فقط. `SYSTEM_ALERT_WINDOW`
  ووصول الإشعارات و`WRITE_SETTINGS`: صلاحيات خاصة تمنحها بنفسك للثيمات
  الاختيارية، وبيانات الإشعارات في الذاكرة فقط لا تُحفظ ولا تُرسل.
- `SET_WALLPAPER`: resetting the wallpaper only when you ask.
  `SYSTEM_ALERT_WINDOW`, notification access and `WRITE_SETTINGS` are
  special accesses you grant yourself for the optional themes; notification
  data lives in memory only, never saved or sent.
- باقي الصلاحيات عادية: خدمة أمامية وإقلاع للعائمات، حالة الشبكة
  والواي فاي لأيقونات اللوحة، اهتزاز ومصباح للبلاطات.
- The rest are normal permissions: foreground service and boot for the
  overlays, network/Wi-Fi state for panel icons, vibrate and flashlight
  for tiles.

## البناء / Building

المتطلبات: JDK 17 وAndroid SDK (build-tools 34). البناء بدون Gradle:

Requirements: JDK 17 and the Android SDK (build-tools 34). No Gradle.
This repository is text-only and has no binary libraries to fetch:
`./fetch-deps.sh` (run automatically by `./build.sh`) is a documented
no-op. The old per-density launcher PNGs were replaced by a vector
adaptive icon (`res/drawable/ic_launcher_*.xml` +
`res/mipmap-anydpi-v26/`); nothing was excluded that needs restoring.

المستودع نصي بالكامل ولا مكتبات ثنائية فيه: `fetch-deps.sh` (يشغّله
`build.sh` تلقائيًا) لا يجلب شيئًا، وأيقونات المشغّل PNG القديمة
استُبدلت بأيقونة متجهة تكيّفية، فلا شيء مستبعَد يحتاج استعادة.

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
./build.sh            # ينتج VideoWallpaper.apk / produces VideoWallpaper.apk
```

عند أول بناء يولّد السكربت مفتاح توقيع خاصًا بك (`videowallpaper-release.p12`
و`signing.properties`) — احتفظ بهما خارج Git ولا تشاركهما؛ بدونهما لا
يمكن تحديث نسخة مثبتة بمفتاح مختلف.

On first build the script generates your own signing key
(`videowallpaper-release.p12` and `signing.properties`) — keep both out of Git
and never share them; without them an installed copy cannot be updated
under a different key.

## المطوّر والتواصل / Developer and contact

**Dev Mishari** — قسم «معلوماتي» داخل التطبيق يجمع روابط التواصل:
واتساب، تيليغرام [@TheLoneSpider](https://t.me/TheLoneSpider)،
قناة تيليغرام [TheLoneSpiderDev](https://t.me/TheLoneSpiderDev)،
إنستغرام [@dev_mishari](https://instagram.com/dev_mishari)،
يوتيوب [@thelonespiderdev](https://youtube.com/@thelonespiderdev)،
وGitHub: [devmishari2007/VideoWallpaper](https://github.com/devmishari2007/VideoWallpaper).

**Dev Mishari** — the in-app "About the developer" section collects
the contact links: WhatsApp, Telegram
[@TheLoneSpider](https://t.me/TheLoneSpider), Telegram channel
[TheLoneSpiderDev](https://t.me/TheLoneSpiderDev), Instagram
[@dev_mishari](https://instagram.com/dev_mishari), YouTube
[@thelonespiderdev](https://youtube.com/@thelonespiderdev), and
GitHub: [devmishari2007/VideoWallpaper](https://github.com/devmishari2007/VideoWallpaper).

## الرخصة / License

MIT — انظر [LICENSE](LICENSE). / MIT — see [LICENSE](LICENSE).
