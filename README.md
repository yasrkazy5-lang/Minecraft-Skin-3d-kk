# Minecraft Skin 3D KK

تطبيق أندرويد يحوّل سكن ماينكرافت (PNG) إلى شخصية ثلاثية الأبعاد مكعبة، ثم يجعلها تقلّد حركات المستخدم مباشرة من كاميرا الهاتف — بدون ARCore.

An Android app that turns a Minecraft skin PNG into a blocky 3D avatar that mimics the user's real-time body, hand, finger, head and eye motion from the phone camera. No ARCore required.

[![Release](https://img.shields.io/badge/APK-Download%20Release-16B8E8)](../../releases/latest)

---

## التحميل | Download

- **APK (موقّع، جاهز للتثبيت):** [`app-release.apk`](../../releases/latest/download/app-release.apk) — release build, موقّع، مصغّر الحجم بـ R8.
- **APK (Debug):** [`app-debug.apk`](../../releases/latest/download/app-debug.apk) — للتشخيص والتطوير.
- التوافق: Android 7.0 (API 24) فأحدث، معماريات `arm64-v8a` و `armeabi-v7a`، OpenGL ES 2.0.

> ملاحظة: التطبيق لا يعمل إلا على جهاز أندرويد حقيقي. لم يتوفر جهاز أو محاكي كاميرا أثناء البناء، لذلك تم التحقق من البناء والاختبارات البرمجية فقط (انظر «حدود التحقق»).

---

## الميزات المنفّذة

### 1. نظام الشخصية 3D (`skin/`, `render/`)
- دعم **Minecraft Classic / Steve** و **Slim / Alex** مع كشف تلقائي للنموذج النحيف وزر تجاوز يدوي.
- دعم صيغتي السكن: **64×64** (الحديث، مع الطبقات الخارجية) و **64×32** (القديم، يُحوَّل تلقائياً إلى تخطيط 64×64 مع عكس الذراع والساق اليسرى).
- خريطة UV كاملة لكل الأوجه الستة لكل صندوق، مرشّح `GL_NEAREST` للحفاظ على البكسل آرت.
- طبقات خارجية (قبعة، جاكيت، أكمام، بناطيل) كصناديق منفوخة تُرسم بمزج ألفا.
- تقسيم الذراعين عند المرفق والرجلين عند الركبة (12 صندوقاً + طبقات) لتمكين ثني الكوع والركبة.
- Rig كامل: جذر، جذع، رأس، كتفان/مرفقان، وركان/ركبتان، أيدٍ وأصابع.
- إضاءة لكل بكسل حسب اتجاه الوجه (`uLightDir`) مع وضع «مسطح» للأجهزة الضعيفة، وظل أرضي ناعم.
- دوران 360° في الاستوديو (سحب + دوران تلقائي + إعادة الزاوية).

### 2. Motion Capture (`mocap/`)
- **MediaPipe Tasks Vision 0.10.21**: `PoseLandmarker` (33 نقطة)، `HandLandmarker` (21 نقطة × يدين)، `FaceLandmarker` (blendshapes للعينين).
- الجسم: اتجاه الجذع (yaw/pitch/roll) وموضع الحوض → دوران كامل للجسم، ميل، وقفز/جلوس (`rootOffsetY`, `rootOffsetX`, `crouch`, `activity`).
- الذراعان واليدان: زوايا الكتف (pitch/roll) والمرفق؛ الأصابع من 21 نقطة لكل يد (قبضة/فرد لكل إصبع بثلاث وصلات، والوصلة الأخيرة تقديرية).
- الرأس والرقبة: yaw/pitch/roll من الأنف والأذنين وخط العينين.
- **معالجة فقدان الأجزاء**: كل مجموعة (جذع، رأس، ذراع، ساق، يد، وجه) لها حالة رؤية مستقلة؛ عند الاختفاء تُحفظ آخر قيمة مؤكدة 700ms ثم تعود بسلاسة للوضع المحايد (مع الاحتفاظ باتجاه الجسم كأفضل تقدير). لا تُخترع أي حركة لأجزاء غير مرئية.
- تنعيم **One Euro Filter** لكل قناة: ثبات عند الوقوف واستجابة سريعة عند الحركة.
- معالجات على خيط منفصل لكاميرا/تتبع، والرسم لا يحجب التحليل (`STRATEGY_KEEP_ONLY_LATEST`).
- فحص `TrackingStatus` (FPS، زمن المعالجة، كامل/جزئي/بحث) يظهر مباشرة في الواجهة.

### 3. نظام الوجه
- اتجاه النظر من blendshapes (`eyeLook*`) يميناً/يساراً/أعلى/أسفل.
- رمش طبيعي لكل عين (`eyeBlink*`).
- رسم العينين كأوجه منفصلة على الوجه مع قصّ داخل محجر العين وجفن متحرك.
- **الفم ثابت تماماً**: لا توجد أي قناة للفم/الفك في `AvatarPose`، ولا يُطلب الميكروفون إطلاقاً (يوجد اختبار وحدة يتحقق من ذلك).

### 4. الخلفيات (`BackgroundsScreen`)
1. **الكاميرا** (معكوسة كالمرآة للكاميرا الأمامية) عبر `SurfaceTexture` خارجي (OES) داخل نفس محرك الرسم.
2. **Chroma Key** أخضر (بألوان جاهزة: أخضر، أخضر فاتح، أزرق، ماجنتا).
3. **شفافة**: المعاينة تعرض مربعات الشطرنج، والتصدير كصورة PNG يحتفظ بقناة ألفا حقيقية (0 خلف الشخصية). الفيديو MP4 لا يدعم ألفا، لذا تُسجَّل فيديوهات الخلفية الشفافة على أخضر Chroma مع إشعار واضح للمستخدم.
4. **صورة من معرض الهاتف** (تُنسخ إلى مساحة التطبيق وتُعرض بقصّ Cover).
5. **لون ثابت** إضافي.
- التغيير فوري أثناء عمل الحركة المباشرة.

### 5. التصوير والتصدير (`capture/`)
- **صور**: رسم فعلي في إطار مخزن FBO بدقة الصورة المختارة (720×1280 / 1080×1920 / 1440×2560) ثم PNG إلى `Pictures/Minecraft Skin 3D KK`.
- **فيديو**: `MediaCodec` (H.264) + `MediaMuxer` عبر سطح إدخال EGL بخيط ومنظور EGL مستقلين (مشتركان مع سياق المعاينة لخلفية الكاميرا)، بدقات 720×1280، 1080×1920، 720×720، 1280×720 وبمعدل 24/30/60 إطاراً ومعدل بت تلقائي.
- التسجيل لا يوقف التتبع: التتبع على خيط الكاميرا والتشفير على خيطه.
- الحفظ في `Movies/Minecraft Skin 3D KK` عبر MediaStore (API 29+) أو الكتابة المباشرة + MediaScanner (API 24–28).

### 6. الواجهة (`ui/`)
- تصميم Pixel Art مستوحى من Minecraft واللوجو المرجعي: ألوان سماوية/داكنة، حدود سميكة، ظل سفلي، أزرار مربعة، أيقونات بكسل 9×9 مرسومة برمجياً.
- الشاشات: **Home، My Skin، Avatar Studio، Live Motion، Backgrounds، Animations، Gallery، Settings**.
- عربية RTL وإنجليزية بالكامل مع تبديل فوري.
- الحركات: وقوف، تلويح، مشي، جري، قفز، انحناء، نظرة حول، رقص، T-Pose.

### 7. الأداء والتوافق (`perf/PerformanceManager`)
- كشف الجهاز: الأنوية، الذاكرة، `memoryClass`، إصدار OpenGL ES، `lowRamDevice` → فئة LOW/MEDIUM/HIGH.
- ضبط تلقائي: دقة تحليل الكاميرا (256×192 / 384×288 / 480×360)، نموذج Pose (lite / full)، FPS المعاينة، جودة الإضاءة، الأصابع، الظل، اليدين.
- تجاوز يدوي من الإعدادات (تلقائي/منخفض/متوسط/عالي).
- لا يتطلب ARCore أو Google Play Services.

### 8. الصلاحيات والخصوصية
- `CAMERA`: تُطلب عند فتح Live Motion فقط مع شرح داخل التطبيق.
- `WRITE_EXTERNAL_STORAGE` (وأيضاً `READ_EXTERNAL_STORAGE`) بحد أقصى Android 9 فقط: لحفظ الصور/الفيديو في المعرض على الإصدارات القديمة.
- تمت إزالة `INTERNET` و `ACCESS_NETWORK_STATE` التي تضيفها المكتبات: التطبيق يعمل دون شبكة ولا يرفع أي بيانات.

---

## البناء

```bash
# المتطلبات: JDK 17، Android SDK (platform 35، build-tools 35.0.0)
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # يحتاج keystore.properties + keystore
./gradlew testDebugUnitTest    # اختبارات الوحدة
```

للتوقيع أنشئ `keystore.properties` في جذر المشروع:
```properties
storeFile=release.keystore
storePassword=***
keyAlias=skin3d
keyPassword=***
```
(بدون هذا الملف يُبنى Release غير موقّع.)

إعادة توليد الموارد المدمجة: `python3 tools/gen_assets.py && python3 tools/gen_icons.py`.

---

## الاختبارات

`./gradlew testDebugUnitTest` — 29 اختبار JUnit على JVM:

| الملف | التغطية |
|---|---|
| `SkinLayoutTest` | قراءة توقيع PNG والأبعاد، قبول 64×64 و64×32 ورفض غيرها، UV لكل وجه (رأس/جسم/أذرع/أرجل)، أكمام Slim، تقسيم الأطراف للكوع/الركبة، بناء 20 صندوقاً مع الطبقات، محاور المفاصل، كشف Slim |
| `PoseSolverTest` | وقوف → زوايا محايدة، رفع ذراع، ثني الكوع للأمام فقط، إدارة الرأس، دوران الجسم من عمق الكتفين، حجب عضو (تثبيت ثم استرخاء)، فقدان الجذع مع حفظ الاتجاه، قبض الأصابع، اتجاه النظر والرمش وعدم وجود قناة للفم، سلوك المرشح، القفز |
| `RenderingAndPerfTest` | توافق اصطلاح الدوران بين المحلل والمحرك، مصفوفة الإسقاط والكاميرا، نسب ماينكرافت، صلاحية كل الحركات، عزل لقطات المشهد، منطق Adaptive Performance، إعدادات الخلفية |

**نتيجة آخر تشغيل: 29/29 ناجحة.**

### حدود التحقق (بصراحة)
- لم يتوفر جهاز أندرويد حقيقي أو محاكي بكاميرا في بيئة البناء، لذلك **لم** يُختبر تشغيل الكاميرا أو MediaPipe أو الرسم على جهاز فعلي، ولا جودة نتائج التتبع الفعلية.
- ما تم التحقق منه فعلياً: نجاح البناء (Debug و Release مصغّر)، نجاح جميع اختبارات الوحدة، توقيع APK (apksigner)، وصحة بيان الحزمة والصلاحيات والأصول والمكتبات الأصلية داخل APK.
- الأصابع تعمل بثلاث وصلات: الوصلة الأخيرة تقديرية من الوصلة الوسطى.
- تحريك العينين يفترض تخطيط العين القياسي في السكن (بكسلات 9–10 و13–14، الصفوف 12–13)؛ يمكن تعطيله من الإعدادات.
- الخلفية الشفافة للفيديو: MP4/H.264 لا يحمل قناة ألفا، لذا يُسجَّل الفيديو على أخضر Chroma (الصور PNG تحتفظ بالشفافية الحقيقية).

---

## بنية المشروع

```
app/src/main/java/com/kkmc/skin3d/
├── Skin3dApp.kt, MainActivity.kt
├── skin/      SkinLayout.kt            (تخطيط UV النقي + الأشكال الهندسية)
├── data/      SettingsRepository.kt, SkinRepository.kt, GalleryRepository.kt
├── render/    Mat4.kt, SceneState.kt, EglCore.kt, AvatarRenderer.kt, AvatarSurfaceView.kt
├── mocap/     MotionTypes.kt, OneEuroFilter.kt, PoseSolver.kt, Animations.kt, MotionTracker.kt, CameraMocapSession.kt
├── capture/   PhotoExporter.kt, VideoRecorder.kt, MediaStoreSaver.kt
├── perf/      PerformanceManager.kt
└── ui/        PixelUI.kt, Strings.kt, SceneBinding.kt, AppRoot.kt + شاشات
app/src/main/assets/models/   pose_landmarker_lite/full, hand_landmarker, face_landmarker
app/src/main/assets/skins/    default_steve.png, default_alex.png, legacy_classic.png
app/src/test/                 اختبارات الوحدة
tools/                        مولّدات السكنات والأيقونات
```

## الترخيص
MIT — راجع [LICENSE](LICENSE). النماذج من MediaPipe (Apache 2.0).
