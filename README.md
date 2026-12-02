# Future Magic TTS 0.1 test 4

معالجة الانقطاع بعد أول كلمة: تقسيم النص الطويل عند حدود الكلمات، استكمال ملف WAV والتحقق منه قبل تمرير الصوت، وتحسين السجل بأكواد الخطأ دون حفظ النص. مسار توافق تجريبي؛ يحتاج تجربة فعلية مع Vocalizer.

تجربة استقرار: إلغاء منضبط، استعادة اتصال المحرك نفسه مرة واحدة قبل إرسال أي صوت، وسجل تشخيص محلي قابل للنسخ والمشاركة دون حفظ النص المنطوق. يحتاج اختبارًا على جهاز فعلي.
مشروع أندرويد 10 فأحدث. يستخدم معرّف الحزمة ومفاتيح الإعدادات نفسها الخاصة بنسخة 0.2. تتطلب الترقية فوق نسخة مثبتة توقيع الحزمتين بالمفتاح نفسه.

اختر المحرك والصوت لكل لغة. تعلن الخدمة أسماء أصوات توجيه ثابتة وتستجيب لفحص بيانات النطق. تظل المعاينة مستقلة عن آخر طلب قراءة خارجي. تُعرض حالة الطلب منذ دخوله إلى خدمة النطق ولا يُحفظ نصه. يمكن لأي تطبيق خارجي أن يغيّر آخر طلب، وتعود الحالة إلى البداية عند إعادة تشغيل عملية التطبيق.

واجهة الإعدادات واختيار الأصوات والتكامل مع واجهة الأصوات في أندرويد مكتوبة بكوتلن. يعالج رست الصوت المتدفق، بما فيه دمج القنوات وإعادة أخذ العينات. يستمر دعم ملف WAV الاحتياطي في جافا.

## البناء على لينكس
يلزم JDK 17 وGradle 8.9 وAndroid SDK 35 وNDK 27.2.12479018 وRust عبر rustup. اضبط ANDROID_HOME على مسار SDK وJAVA_HOME على مسار JDK. نفّذ من جذر المشروع:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
sdkmanager "platforms;android-35" "ndk;27.2.12479018"
bash checks/run.sh
gradle :app:assembleDebug
```

يبني مسار GitHub Actions المشروع ويُرفق APK بعد نجاح الاختبارات والبناء. للاختبار على الجهاز، استخدم المعاينة ثم اختر Future Magic في قارئ الشاشة، وتنقّل بين عناصر عربية وإنجليزية وصينية وافتح «آخر طلب قراءة من خارج التطبيق».

تُوجّه الحروف اللاتينية إلى الصوت الإنجليزي، والعربية إلى العربي، وحروف هان إلى الصيني، حتى إذا أرسل قارئ الشاشة تلميحًا بلغة مختلفة. تُسمّى الإصدارات التجريبية التالية 0.1 test 2 ثم 0.1 test 3، ويُسمّى الإصدار المستقر 0.1. يزداد versionCode عند كل تحديث.


## Independent installation
Package app.futuremagic.tts.compat installs alongside the old app.futuremagic.tts.voices. Reconfigure voices in this version. Do not remove the working speech engine before testing. This debug-signed package is not an in-place update.

## Test 5
Native output sample rate, direct PCM16 copy, smaller paced output chunks, delayed callback start, request IDs, caller UID and cancellation diagnostics. Downstream rejection is terminal; no duplicate error or engine shutdown for an already validated WAV. Separate test package, actual phone test required.
