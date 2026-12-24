# دليل تثبيت وتشغيل منصة «ديجيتال» (Setup & Deployment Guide)

## 1. تشغيل خادم Node.js المستقل (بدون Firebase أو Supabase)

المتطلب الوحيد: **Node.js 20+** (الخادم مبني بدون تبعيات خارجية ثقيلة).

```bash
cd server
cp .env.example .env
# عدّل ملف .env وضع مفاتيحك السرية على الخادم فقط
npm test     # تشغيل اختبارات التكامل
npm start    # تشغيل الخادم على المنفذ 8080
```

### بوابة الويب ولوحة الإدارة
بعد تشغيل الخادم:
- الصفحة الرئيسية: `http://localhost:8080/`
- صفحة تحميل APK وسجل التغييرات: `http://localhost:8080/download`
- لوحة الإدارة المحمية: `http://localhost:8080/admin` (تُنشئ كلمة مرور الإدارة لأول مرة من الشاشة إذا لم يُضبط `ADMIN_BOOTSTRAP_PASSCODE` في `.env`).

### النسخ الاحتياطي لقاعدة بيانات ملفات JSON
```bash
cd server
npm run backup
```
أو عبر زر **"إنشاء نسخة احتياطية JSON"** داخل لوحة الإدارة المحمية.

---

## 2. كيفية الحصول على متغيرات البيئة (توضع في `server/.env` فقط)

1. **`BREVO_API_KEY` و `BREVO_SENDER_EMAIL`**:
   - أنشئ حسابًا على Brevo وأكّد بريد الإرسال.
   - انسخ مفتاح API من: `Settings > SMTP & API > API Keys`.
   - لن يرسل الخادم بريدًا وهميًا إن كان المفتاح فارغًا، بل يرجع `BREVO_NOT_CONFIGURED`.
2. **`GOOGLE_CLIENT_ID` و `GOOGLE_CLIENT_SECRET`**:
   - من Google Cloud Console > `APIs & Services > Credentials`.
   - أنشئ OAuth 2.0 Client ID لنوع Web (يُستخدم للتحقق على الخادم) وAndroid (بـ package name `com.aistudio.digitalchat.dgtlxq` وبصمة SHA-1).
3. **`JWT_ACCESS_SECRET` و `JWT_REFRESH_SECRET` و `SIGNED_URL_SECRET`**:
   - ولّد سلاسل عشوائية قوية عبر: `node -e "console.log(require('crypto').randomBytes(48).toString('hex'))"`.
4. **خادم TURN لمكالمات WebRTC (`deploy/turnserver.conf`)**:
   - ثبّت `coturn` على خادم Linux VPS وانسخ `deploy/turnserver.conf` بعد تغيير كلمة المرور والنطاق.
   - أضف `TURN_URLS`, `TURN_USERNAME`, `TURN_CREDENTIAL` إلى `server/.env`.

---

## 3. تشغيل الدومين المجاني عبر ngrok

1. ثبّت التبعية داخل مجلد الخادم:
   ```bash
   cd server
   npm install
   ```
2. أنشئ ملف `server/.env` (مُضاف إلى `.gitignore` حتى لا يُرفع إلى Git أبدًا) وضع فيه:
   ```env
   NGROK_ENABLED=true
   NGROK_AUTHTOKEN=ضع_توكن_ngrok_الخاص_بك_هنا
   NGROK_DOMAIN=composure-hatchet-parasail.ngrok-free.dev
   PORT=8080
   LOCAL_HOST=127.0.0.1
   ```
   > **تحذير أمني:** لا تضع `NGROK_AUTHTOKEN` داخل APK أو الكود المصدري أو مستودع عام، وإذا شاركت التوكن في محادثة أو ملف عام قم بإعادة توليده (Revoke/Rotate) من لوحة ngrok.
3. شغّل الخادم مع النفق:
   ```bash
   npm run start:tunnel
   ```
   سيطبع الخادم الرابط العام `Public (ngrok): https://composure-hatchet-parasail.ngrok-free.dev` ويُحدّث `publicBaseUrl` تلقائيًا لروابط الوسائط والمكالمات والدعوات.

---

## 4. ربط تطبيق Android APK بالخادم

1. التطبيق مضبوط افتراضيًا على النطاق العام `https://composure-hatchet-parasail.ngrok-free.dev` مع إرسال ترويسة `ngrok-skip-browser-warning: true` تلقائيًا لتجاوز صفحة التحذير المجانية لـ ngrok.
2. لتغييره في أي وقت، اضغط زر **«الخادم»** في شريط الحالة العلوي (أو من الإعدادات > **الخادم المستقل**).
3. أدخل عنوان الخادم:
   - عبر ngrok المجاني: `https://composure-hatchet-parasail.ngrok-free.dev`
   - للمحاكي المحلي مع خادم يعمل على جهازك: `http://10.0.2.2:8080`
4. اضغط **حفظ وفحص الاتصال** ليتم جلب `Feature Flags` وحالة تكاملات Brevo وGoogle OAuth تلقائيًا.

> **ملاحظة التحديثات:** تفعيل/تعطيل الميزات أو تغيير حدود المجموعات/الملفات/مدة تعديل الرسائل يتم مباشرةً من لوحة الإدارة دون إعادة بناء APK. التغييرات الأصلية في شاشات Kotlin أو الأذونات أو بروتوكول التشفير تتطلب بناء ورفع APK جديد من لوحة الإدارة.
