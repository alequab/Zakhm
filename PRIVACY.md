<div dir="rtl">

# سياسة خصوصية زخم · Zakhm privacy policy

[English](#english)

## العربية

**آخر تحديث:** 30 ديسمبر 2026

تشمل هذه السياسة تطبيق زخم (`app.zakhm`) لهواتف Android، من المطوّر Alequab، سواء نزّلته من Google Play أو من [GitHub](https://github.com/alequab/Zakhm).

**باختصار:** لا حسابات في زخم ولا إعلانات ولا مشتريات. يبقى موقعك ورحلاتك وسياراتك على هاتفك، ما لم تصدّر رحلة بنفسك. ولا يصل إلى المطوّر أي شيء عن استخدامك إلا إذا شغّلت تقارير الاستخدام.

### ما يقرؤه التطبيق، ولماذا

- **الموقع الدقيق:** لقراءة سرعة السيارة من GPS، ولإظهار السيارة على خريطة التطبيق، ولحفظ مسار الرحلة وارتفاعها أثناء تسجيلها فقط. يقرؤه التطبيق وهو مفتوح على الشاشة فقط، ولا يقرؤه في الخلفية أبدًا.
- **حساسات الحركة:** لحساب قوة G، وللمساعدة في حساب السرعة.
- **البلوتوث:** للوصول إلى محوّل OBD-II الذي تختاره، وللتعرف على السيارة من البلوتوث الخاص بها إذا ربطته.
- **سرعة السيارة وما يعرّف بها:** إذا اخترت OBD-II، يقرأ التطبيق سرعة السيارة ورقم هيكلها (VIN) من المحوّل. وإذا استخدمت Android Auto، يقرأ سرعة السيارة وطرازها. ولا يستخدم رقم الهيكل والطراز إلا للتعرف على سيارتك المحفوظة.

### ما يبقى على هاتفك

- الرحلات المحفوظة: مسارها ووقتها وارتفاعها وسرعتها وقوة G فيها.
- السيارات المحفوظة: أسماؤها، ورقم الهيكل أو الطراز، وعنوان المحوّل أو البلوتوث، وأعلى القيم، والألوان.
- قراءات الحساسات الخام للرحلات التي سجّلتها. لا تتضمن أي موقع ولا رقم هيكل.
- إعداداتك.

يحفظ التطبيق ذلك كله في مساحته الخاصة على هاتفك، ولا يشمله النسخ الاحتياطي في Android.

### ما يغادر هاتفك

**عندما تصدّر بياناتك أو تشاركها بنفسك.** يحصل التطبيق الذي تختاره على مسار الرحلة التي تصدّرها. وإذا اخترت خرائط Google، فتُرسَل إلى Google أماكن على طول الطريق، عددها 11 على الأكثر. وتخضع هذه البيانات بعد ذلك لسياسة التطبيق الذي اخترته.

**تقارير الاستخدام، إذا شغّلتها.** هي متوقفة حتى تشغّلها من الإعدادات، ثم **الأدوات**، ثم **ساعد في تحسين زخم**. وبعد كل استخدام، يصل إلى المطوّر تقرير فيه:

- طراز الهاتف، وإصدار Android، وإصدار التطبيق، وهل جاء من Google Play أو من GitHub.
- يوم الاستخدام، ومدة فتح التطبيق، ومتى سحبت للبدء وعدد مرات السحب، وعدد الرحلات التي سجّلتها.
- مصدر السرعة ودقته، والمدة التي احتاج إليها GPS وقوة G للبدء، وعدد مرات انقطاعهما، وهل اتصل محوّل OBD-II وعدد مرات إخفاقه.
- الموضع الذي توقف عنده التطبيق في شيفرته، إذا توقف فجأة.
- رقم عشوائي ينشئه التطبيق عندما تشغّل التقارير، لتمييز تقارير هاتف عن تقارير هاتف آخر. لا يرتبط باسمك ولا بحسابك في Google ولا بأي رقم يخص هاتفك.

لا يتضمن التقرير موقعك أو سرعتك أو قيم G أو سيارتك أبدًا. ولا تُستخدم التقارير إلا لمعرفة أين يسوء عمل التطبيق وإصلاحه. لا تُباع ولا تُشارَك مع أحد، ولا تُستخدم للإعلانات. تنتقل التقارير مشفّرة (HTTPS) إلى خادم المطوّر، وهو لدى شركة استضافة تعالجها نيابةً عنه.

**عنوان IP.** يرى الخادم عنوان IP لهاتفك عند كل طلب، كما في أي طلب عبر الإنترنت. يُستخدم العنوان للحظات للحد من كثرة الطلبات، ولا يُحفظ مع التقارير.

**البحث عن التحديثات، في النسخة التي من GitHub فقط.** عند كل تشغيل وكل 12 ساعة، تسأل هذه النسخة خادم المطوّر عن أحدث إصدار. لا يحمل هذا الطلب أي بيانات عنك. أما النسخة التي من Google Play فلا تفعل ذلك، لأن المتجر يحدّثها.

### مدة الاحتفاظ بالبيانات وكيفية حذفها

- كلما وصل تقرير جديد إلى الخادم، يَحذف الخادم كل تقرير مضى عليه أكثر من 90 يومًا.
- عندما توقف التقارير، يُحذف الرقم العشوائي من هاتفك ومعه كل تقرير لم يُرسل بعد. ولا يستطيع المطوّر بعدها معرفة أي التقارير السابقة كانت منك، وهي تُحذف من الخادم بالطريقة نفسها.
- يمكنك حذف أي رحلة من الخريطة، وحذف السيارات من الإعدادات، ثم **السيارة**.
- عندما تلغي تثبيت التطبيق، يُحذف كل ما حفظه على هاتفك. أما الملفات التي صدّرتها إلى تطبيقات أخرى فتبقى فيها.
- يمكنك سحب إذن الموقع أو البلوتوث في أي وقت من إعدادات Android. ودون الموقع الدقيق لا تعمل شاشة السرعة وقوة G.

### العمر

زخم موجّه إلى من بلغ 14 سنة أو أكثر، أما تقارير الاستخدام فلمن بلغ 16 سنة أو أكثر فقط. وليس التطبيق موجّهًا إلى الأطفال الأصغر سنًا، ولا يجمع بيانات عنهم عن علم.

### التغييرات في هذه السياسة

يُنشر أي تغيير في هذه الصفحة مع تاريخ جديد، وتبقى الإصدارات السابقة في [سجل الصفحة](https://github.com/alequab/Zakhm/commits/main/PRIVACY.md).

### التواصل

لأي سؤال أو طلب عن خصوصيتك، راسل المطوّر على البريد الإلكتروني الظاهر في صفحة زخم على Google Play، أو افتح [مشكلة (Issue) على GitHub](https://github.com/alequab/Zakhm/issues). ما تكتبه على GitHub يراه الجميع.

</div>

---

## English

**Last updated:** 30 December 2026

This policy covers the Android app Zakhm (زخم, `app.zakhm`), made by Alequab, whether you got it from Google Play or from [GitHub](https://github.com/alequab/Zakhm).

**In short:** Zakhm has no accounts, no ads and no purchases. Your location, drives and cars stay on your phone, unless you export a drive yourself. The developer receives nothing about your use unless you turn on usage reports.

### What the app reads, and why

- **Precise location:** to read the car's speed from GPS, to show the car on the app's map, and to save a drive's path and height only while you record it. The app reads it only while it is open on the screen, and never in the background.
- **Motion sensors:** to work out G-force, and to help work out the speed.
- **Bluetooth:** to reach the OBD-II adapter you choose, and to recognise the car by its own Bluetooth if you link it.
- **The car's speed and what identifies the car:** if you choose OBD-II, the app reads the car's speed and its VIN from the adapter. If you use Android Auto, it reads the car's speed and model. It uses the VIN and the model only to recognise your saved car.

### What stays on your phone

- Saved drives: their path, time, height, speed and G-force.
- Saved cars: their names, VIN or model, adapter or Bluetooth address, peak values and colours.
- Raw sensor readings of the drives you recorded. They contain no position and no VIN.
- Your settings.

The app keeps all of this in its own space on your phone, and Android's backup doesn't copy it.

### What leaves your phone

**When you export or share it yourself.** The app you choose gets the path of the drive you export. If you choose Google Maps, up to 11 places along the road are sent to Google. After that, the policy of the app you chose applies to this data.

**Usage reports, if you turn them on.** They are off until you turn them on in settings, then **Tools**, then **Help improve Zakhm**. After each use, a report then goes to the developer with:

- The phone's model, the Android version, the app's version, and whether the app came from Google Play or GitHub.
- The day of use, how long the app was open, when you swiped to start and how many times, and how many drives you recorded.
- The speed source and how exact it was, how long GPS and G-force took to start and how often they were lost, whether the OBD-II adapter connected and how often it failed.
- The place in the app's code where it crashed, if it did.
- A random number that the app makes when you turn reports on, to tell one phone's reports from another's. It isn't linked to your name, your Google account or any number of your phone.

A report never contains your location, speed, G values or car. Reports are used only to find out where the app works badly and to fix it. They aren't sold, shared with anyone or used for ads. They travel encrypted (HTTPS) to the developer's server, which runs at a hosting company. That company processes them for the developer.

**IP address.** The server sees your IP address with each request, as with any internet request. It is used for a moment to limit how many requests come in, and isn't saved with the reports.

**The check for updates, only in the copy from GitHub.** Each time it starts and every 12 hours, this copy asks the developer's server for the newest version. The request carries no data about you. The copy from Google Play doesn't do this, because the store updates it.

### How long data is kept, and how to delete it

- Each time a new report arrives, the server deletes every report that is more than 90 days old.
- When you turn reports off, the random number and any report not sent yet are deleted from your phone. After that, the developer can't tell which earlier reports were yours, and the server deletes them in the same way.
- You can delete any drive on the map, and cars in settings, then **Car**.
- When you uninstall the app, everything it saved on your phone is deleted. Files that you exported to other apps stay there.
- You can take back the location or Bluetooth permission at any time in Android's settings. Without precise location, the speed and G-force screen doesn't work.

### Age

Zakhm is for people aged 14 or older, and usage reports are only for people aged 16 or older. The app isn't aimed at younger children and doesn't knowingly collect data about them.

### Changes to this policy

Any change is published on this page with a new date, and earlier versions stay in the [page's history](https://github.com/alequab/Zakhm/commits/main/PRIVACY.md).

### Contact

For any question or request about your privacy, write to the developer at the email address shown on Zakhm's page on Google Play, or open an [issue on GitHub](https://github.com/alequab/Zakhm/issues). Everyone can see what you write on GitHub.
