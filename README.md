# Minecraft Survival AI

مساعد عربي مرافق للعبة Minecraft Bedrock على Android. المشروع في مرحلة Alpha مبكرة.

## الحالة الحالية
- واجهة Android أولية باستخدام Kotlin وJetpack Compose.
- خدمة نافذة عائمة (Overlay) بإذن صريح من المستخدم.
- إعداد أولي لاتصال Groq Chat Completions.
- التقاط شاشة مستمر بمعدل مستهدف 10 FPS وحفظ أحدث إطار بدقة قصوى 854×480 أو 480×854.
- خدمة Accessibility داخلية لإرسال إيماءات اللمس بعد تفعيلها يدوياً.
- أضيف وكيل بصري تجريبي يختار حركة واحدة كل نحو 2.2 ثانية ويحفظ المرحلة والهدف والذاكرة القصيرة؛ لا يزال بعيداً عن التختيم الذاتي الكامل.

## المتطلبات
- Android Studio حديث أو بيئة Android Gradle.
- Android SDK 35.
- Android 8.0 (API 26) أو أحدث.
- مفتاح Groq يضيفه المستخدم بنفسه داخل التطبيق للاختبار.

## تشغيل المشروع
افتح المستودع في Android Studio ثم شغّل مهمة `assembleDebug`.
يمكن تنزيل APK التجريبي من تبويب Actions بعد نجاح بناء GitHub Actions.

## الأمان
لا تضع مفاتيح API في ملفات المصدر أو GitHub أو APK. إدخال المفتاح داخل التطبيق في هذه النسخة مخصص للاختبار الشخصي فقط؛ الاتصال المباشر من APK لا يحمي المفتاح من مستخدم يملك الجهاز. قبل النشر العام يجب نقل استدعاءات Groq إلى خادم وسيط يحتفظ بالمفتاح في Secrets.

## النسخة الأولى: الرؤية والتحكم
1. ثبّت APK من GitHub Actions بعد نجاح البناء.
2. افتح نافذة Survival AI وابدأ التقاط الشاشة؛ وافق على مشاركة الشاشة.
3. افتح إعدادات إمكانية الوصول من زر «إعداد خدمة التحكم باللعبة» وفعّل Survival AI Game Control.
4. استخدم «اختبار حركة للأمام» للتحقق من أن اللعبة تستقبل الإيماءة. قد تحتاج معايرة موضع عصا الحركة حسب تخطيط أزرار اللعبة.
5. أوقف الالتقاط من زر «إيقاف الرؤية المستمرة» عند الانتهاء.

## ما لا تنجزه النسخة الأولى بعد
هذه نسخة تجريبية للتحكم البصري بخطوة واحدة في كل دورة. النموذج يفسر لقطة الشاشة ويختار حركة من قائمة محدودة، لكنه لا يملك بعد كاشف HUD متخصصاً أو إدارة موثوقة للمخزون والوصفات أو تنقلاً طويل المدى أو خطة تنفيذ كاملة للوصول إلى Nether وEnd وهزيمة Ender Dragon. هذه المزايا تحتاج مراحل تطوير واختبار إضافية.

## Groq
واجهة Chat Completions: `https://api.groq.com/openai/v1/chat/completions`.
راجع [توثيق Groq](https://console.groq.com/docs/api-reference).


## Survival AI Player 0.5.0-alpha — experimental autonomous control

This branch adds an experimental visual control loop for Minecraft Bedrock:
- Screen capture target: 10 FPS; frames are downscaled to at most 854x480 landscape / 480x854 portrait.
- Vision inference: one decision about every 2.2 seconds, subject to network/model latency and Groq API limits. Capture FPS is not AI decision FPS.
- The Qwen 3.8 27B vision model returns one constrained JSON action per decision.
- AccessibilityService validates the action and sends a touch gesture. The default touch coordinates assume Minecraft's standard landscape touch layout and may require calibration.
- Recent decisions and agent status are stored locally.

### Start the experimental agent
1. Install the APK built from this branch (applicationId remains `com.survivalai`; versionCode is now 5).
2. Open the app and save your own Groq API key in the app's encrypted Android Keystore-backed settings.
   - For an in-place update over an earlier GitHub Actions APK, configure the repository Actions secret `ANDROID_DEBUG_KEYSTORE_BASE64` with the same debug keystore used by that installed APK. Without the matching signing key, Android may reject the update.
3. Grant the app overlay permission if you use the floating panel.
4. Enable **Survival AI Game Control** in Android Accessibility settings.
5. Open Minecraft Bedrock in landscape mode and load a disposable test world.
6. Start screen capture and approve Android's screen-sharing prompt.
7. In the floating panel, start the autonomous player. Use the stop button immediately if controls behave unexpectedly.

### Important status
This is an experimental single-action visual agent, not a completed Ender Dragon speedrunner. It can inspect frames, choose among a small allow-list of movement/look/jump/attack/use actions, execute them, and retain a short local action history. It does not yet reliably manage inventory menus, crafting recipes, navigation, Nether/End progression, stronghold finding, or the Ender Dragon fight. The touch map is a default and must be calibrated against the user's in-game control layout. Never test first in a valuable survival world.
