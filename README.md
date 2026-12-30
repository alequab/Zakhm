<div align="center">

<img src="docs/readme/opening-kufic.svg" width="560" alt="بسم الله الرحمن الرحيم، والصلاة والسلام على رسول الله">

<h4 dir="rtl">زخم · Zakhm</h4>

<p dir="rtl"><b>سرعة سيارتك وقوة التسارع على هاتفك، بدون أي أجهزة إضافية.</b></p>

<p>Your car's speed and G-force on your phone, with no extra hardware.</p>

<img src="docs/readme/badge-ar-license.svg" alt="الترخيص: مجاني للأفراد"> <img src="docs/readme/badge-ar-lang.svg" alt="اللغة: العربية والإنجليزية"> <img src="docs/readme/badge-ar-auto.svg" alt="Android Auto: السرعة"> <img src="docs/readme/badge-ar-obd.svg" alt="OBD-II: ELM327"> <img src="docs/readme/badge-ar-kotlin.svg" alt="مبني على: Kotlin Compose"> <img src="docs/readme/badge-ar-platform.svg" alt="المنصة: أندرويد 8.0 فأحدث"> <a href="https://github.com/alequab/Zakhm/releases/latest"><img src="docs/readme/badge-ar-release.svg" alt="الإصدار: 1.8.0"></a>

[![release](https://img.shields.io/github/v/release/alequab/Zakhm?label=release&color=2ea44f&style=flat-square)](https://github.com/alequab/Zakhm/releases/latest) ![Android](https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square) ![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7f52ff?style=flat-square) ![OBD-II](https://img.shields.io/badge/OBD--II-ELM327-5cb8ff?style=flat-square) ![Android Auto](https://img.shields.io/badge/Android%20Auto-speed-5cb8ff?style=flat-square) ![Arabic and English](https://img.shields.io/badge/Arabic%20%7C%20English-4cc38a?style=flat-square) [![Free for individuals](https://img.shields.io/badge/license-free%20for%20individuals-e36209?style=flat-square)](LICENSE)

<p dir="rtl"><a href="#العربية">العربية</a> · <a href="#المزايا">المزايا</a> · <a href="#البدء-السريع">البدء السريع</a> · <a href="#كيف-يعمل">كيف يعمل</a> · <a href="#السلامة-والخصوصية">السلامة والخصوصية</a></p>

<p><a href="#english">English</a> · <a href="#features">Features</a> · <a href="#quick-start">Quick start</a> · <a href="#how-it-works">How it works</a> · <a href="#safety-and-privacy">Safety and privacy</a></p>

</div>

---

<div dir="rtl" lang="ar">

## العربية

**زخم** تطبيق أندرويد يعرض سرعة سيارتك وقوة التسارع (G) باستخدام حساسات هاتفك. ويمكنه أيضًا قراءة السرعة من السيارة عبر محوّل OBD-II أو Android Auto، ويرسم الرحلات التي تسجّلها على خريطة خاصة به. لا يحتاج إلى حساب ولا يعرض إعلانات.

<table>
<tr>
<td width="33%"><img src="docs/images/dashboard-ar.png" alt="لوحة العدادات بالعربية: السرعة 97 كم/س ودائرة قوة G"><p align="center"><b>لوحة العدادات</b></p></td>
<td width="33%"><img src="docs/images/settings-ar.png" alt="صفحة الإعدادات بالعربية بمجموعاتها وأيقوناتها"><p align="center"><b>الإعدادات</b></p></td>
<td width="33%"><img src="docs/images/drives-ar.png" alt="رحلة على خريطة التطبيق ملوّنة حسب السرعة، وتحتها السرعة على طول الطريق"><p align="center"><b>الخريطة</b></p></td>
</tr>
</table>

<p align="center">رُسمت هذه الصور من شاشات التطبيق نفسه بقراءات ورحلات تجريبية.</p>

### المزايا

<table>
<tr>
<td width="50%" valign="top"><b>السرعة</b><br>بالكيلومتر أو الميل في الساعة، بدمج GPS مع مقياس التسارع لتقليل التأخير.</td>
<td width="50%" valign="top"><b>مقياس G</b><br>يفصل بين التسارع والفرملة والانعطاف، مع أعلى القيم لكل اتجاه. اعرضه كحركة السيارة أو كما يشعر به السائق، وكبّر الدائرة حتى 0.5 G. ثلاثة أشكال: دائرة أو حلقة أو نافذة تضيء أشرطتها في جهة الدفع كشاشات سيارات الفورمولا، ويبقى العرض ثابتًا لا يرمش مع مطبات الطريق. اضغط على العداد أو الدائرة لتملأ الشاشة.</td>
</tr>
<tr>
<td valign="top"><b>مصدر السرعة</b><br>GPS الهاتف أو محوّل OBD-II أو Android Auto، مع التحول إلى GPS إذا توقف مصدر السيارة.</td>
<td valign="top"><b>حفظ السيارات</b><br>تحتفظ كل سيارة بمصدر السرعة والمعايرة وأعلى القيم الخاصة بها.</td>
</tr>
<tr>
<td valign="top"><b>التعرف على السيارة</b><br>برقم الهيكل (VIN) عبر OBD-II، أو بالطراز عبر Android Auto، أو بـ Bluetooth السيارة نفسها عند اتصال الهاتف به. ويجرّب التطبيق محوّل كل سيارة محفوظة، فيعرف السيارة من المحوّل الذي يجيب. تُحمَّل السيارة المعروفة تلقائيًا، ويسألك التطبيق قبل حفظ سيارة جديدة.</td>
<td valign="top"><b>أي زاوية تثبيت</b><br>يحدد التطبيق بنفسه اتجاه الأسفل والأمام، ويصحح أثر المنحدرات.</td>
</tr>
<tr>
<td valign="top"><b>العربية والإنجليزية</b><br>تخطيط من اليمين إلى اليسار، مع اختيار اللغة من الإعدادات على أندرويد 13 أو أحدث.</td>
<td valign="top"><b>قراءات صادقة</b><br>تُعلَّم السرعة كتقدير عند فقدان GPS، ثم تُخفى بعد ثوانٍ قليلة.</td>
</tr>
<tr>
<td valign="top"><b>خريطة خاصة بالتطبيق</b><br>ترسم طرق الرحلات التي تسجّلها، دون شوارع أخرى ودون تنزيل أي شيء. يمتد الطريق خلف السيارة أثناء التسجيل. افتح رحلة محفوظة لتراها ملوّنة حسب السرعة أو قوة G، مع علامات للانطلاقات والفرملة القوية والانعطافات والتوقفات وأعلى سرعة وانقطاع GPS. المس أي موضع من الطريق لتقرأ قيمه، أو أعد عرض الرحلة.</td>
<td valign="top"><b>التصدير إلى خرائط أخرى</b><br>افتح الرحلة في Google Earth، أو في خرائط Google على هيئة مسار، أو بصيغة GPX في تطبيقات مثل OsmAnd وOrganic Maps، أو أرسل ملف KMZ أو GPX. يكون ملف KMZ ملوّنًا حسب السرعة مع دليل للألوان، ويحمل العلامات وأسهم الاتجاه وشريطًا زمنيًا وجولة تحليق مع الرحلة وجدارًا ثلاثي الأبعاد يرتفع بارتفاع السرعة ومسارًا ملوّنًا حسب قوة G.</td>
</tr>
<tr>
<td valign="top"><b>تحديث من داخل التطبيق</b><br>إشعار عند صدور إصدار جديد، وتنزيل موثَّق بضغطة، ويبقى التثبيت بموافقتك.</td>
<td valign="top"><b>مظهر لكل سيارة</b><br>ثمانية ألوان جاهزة أو ألوانك الخاصة، ويتغيّر المظهر مع تغيّر السيارة وتبقى الأرقام واضحة.</td>
</tr>
<tr>
<td valign="top"><b>ملاحظة تحريك الهاتف</b><br>إذا تحرّك الهاتف أثناء القيادة، يلاحظ التطبيق ذلك ويعيد المعايرة بدل عرض قراءات خاطئة.</td>
<td valign="top"><b>الهاتف في اليد</b><br>عندما تمسك الهاتف، تتوقف قراءة قوة G وأعلى القيم خلال أقل من ثانية، ثم تعود بعد أن تعيده إلى الحامل.</td>
</tr>
<tr>
<td valign="top"><b>يتعلّم كل سيارة</b><br>يقيس تأخر سرعة OBD-II وGPS، ومقدار خطأ عداد السرعة، واهتزاز السيارة واقفة وسائرة، ويحفظ ذلك لكل سيارة. ويتعلّم أيضًا دقة GPS الحقيقية في هاتفك بمقارنته بسرعة السيارة.</td>
<td valign="top"><b>OBD-II أسرع</b><br>طلبات أسرع واتصال Bluetooth LE بأولوية عالية، فتصل قراءات السرعة عدة مرات في الثانية.</td>
</tr>
<tr>
<td valign="top"><b>قطع اتصال OBD-II</b><br>زر في الإعدادات يحرر المحوّل لتطبيق آخر، ثم يعيد الاتصال متى شئت.</td>
<td valign="top"><b>إعدادات مرتبة</b><br>مجموعات بأيقونات تعرض قيمتها الحالية، وتفتح كل واحدة صفحة كاملة، بعمودين في الوضع الأفقي.</td>
</tr>
<tr>
<td valign="top"><b>دليل الاستخدام</b><br>خمس خطوات قصيرة في الإعدادات تشرح تثبيت الهاتف ومصدر السرعة والقيادة وملء الشاشة وحفظ الرحلات.</td>
<td valign="top"><b>وضع القيادة</b><br>زر من الأزرار في أسفل الشاشة. تبقى السرعة وقوة G والحالة وزر التسجيل فقط، فورًا ثم بعد كل 20 ثانية دون لمس، ولمسة تعيد الباقي. وزر التسجيل حاضر في اللوحة وفي ملء الشاشة.</td>
</tr>
<tr>
<td valign="top"><b>معايرة أسرع</b><br>يعرف التطبيق اتجاه الأسفل من ثوانٍ قليلة من القيادة دون انتظار توقف. ويقارن الزاوية المحفوظة للسيارة بما يشعر به الهاتف قبل أن يستعملها، ويثبّتها عند كل توقف. وإذا كان Bluetooth متوقفًا، يعرض زرًا لتشغيله وينتظر بهدوء.</td>
<td valign="top"><b>السرعة عند الانطلاق</b><br>بعد التوقف، قد يبقى GPS الهاتف على الصفر بضع ثوانٍ والسيارة تتحرك. يشعر التطبيق بدفعة الانطلاق فيعرض السرعة قبل GPS، إذا كان في الهاتف جيروسكوب.</td>
</tr>
</table>

### البدء السريع

**المتطلبات:** هاتف بنظام أندرويد 8.0 أو أحدث فيه GPS ومقياس تسارع، ويُفضَّل وجود جيروسكوب.

1. نزّل أحدث ملف `Zakhm-*.apk` من صفحة [الإصدارات](https://github.com/alequab/Zakhm/releases/latest).
2. افتح الملف على هاتفك، واسمح بالتثبيت من هذا المصدر إذا طلب أندرويد ذلك.
3. اسمح بالموقع الدقيق عندما يطلبه التطبيق.

**أول استخدام:**

1. ثبّت الهاتف جيدًا في حامل والسيارة متوقفة.
2. اسحب على الشاشة لتبدأ السرعة وقوة G، ثم اترك الهاتف ثابتًا بضع ثوانٍ. لا يقيس التطبيق شيئًا قبل السحب، فلا تُحسب حركة الهاتف في يدك.
3. انتظر في الخارج حتى تختفي رسالة GPS.
4. قُد بشكل طبيعي، فتختفي رسالة المعايرة بعد أن تسرّع ثم تبطئ قليلًا، أو تنعطف يمينًا ويسارًا.

يطلب التطبيق السحب من جديد إذا فتحته بعد غياب أكثر من 5 دقائق، أو أخذت الهاتف من مكانه والسيارة واقفة.

إذا حرّكت الهاتف داخل الحامل، فسيعيد التطبيق المعايرة غالبًا من تلقاء نفسه. ويمكنك أيضًا الضغط على أيقونة الإعدادات ثم **الأدوات** ثم **معايرة**.

لتغيير الألوان، افتح الإعدادات ثم **السيارة** ثم **المظهر**.

**حفظ رحلة ورؤيتها على الخريطة:**

1. اضغط **تسجيل** في أسفل الشاشة، وأبقِ التطبيق مفتوحًا على الشاشة أثناء القيادة، فمغادرته تنهي التسجيل. ولترى الطريق يمتد خلف السيارة، اضغط **الخريطة** قبل أن تنطلق.
2. عند الوصول، اضغط **إيقاف التسجيل** على الخريطة، أو زر التسجيل مرة أخرى في اللوحة. تجد كل رحلاتك في **الخريطة** تحت **الرحلات المحفوظة**.
3. افتح رحلة، ثم المس الطريق أو الأعمدة التي تحته لتقرأ السرعة وقوة G في ذلك المكان. ويعيد زر التشغيل عرض الرحلة. واختر من **السرعة** و**قوة G** ما تدل عليه الألوان: الأزرق للأبطأ أو الأضعف، والأحمر للأسرع أو الأقوى.
4. اضغط **تصدير إلى Google Earth أو خريطة أخرى**، ثم اختر الوجهة:
   - &rlm;**Google Earth:** يجب أن يكون مثبّتًا على الهاتف.
   - **خرائط Google:** لا تفتح ملفات الرحلات، فتحصل على مسار يمر بأماكن على طول الطريق، عددها 11 على الأكثر، وترسم طريقها بينها بنفسها.
   - **تطبيق خرائط آخر:** يفتح الرحلة بصيغة GPX في تطبيق مثل OsmAnd أو Organic Maps.
   - &rlm;**KMZ** و**GPX:** لإرسال الملف أو حفظه، إلى حاسوب مثلًا.
5. في Google Earth، اضغط أي علامة لترى بطاقتها، مثل زمن الانطلاق من 0 إلى 100 أو مسافة الفرملة أو مدة التوقف. وتجد كل طبقة في قائمة الرحلة: **الانطلاقات** و**التوقفات** و**علامات المسافة** و**الاتجاه** و**انقطاع إشارة GPS** و**GPS ضعيف**.
6. لرؤية جدار السرعة، فعّل **جدار السرعة (ثلاثي الأبعاد)** من قائمة الرحلة ثم أمل العرض. ولتلوين المسار حسب قوة G، فعّل **المسار حسب قوة G**. وللتحليق مع الرحلة، شغّل **التحليق مع الرحلة**.

يحفظ Google Earth كل رحلة يفتحها، ولا يفتح الملف نفسه مرتين. فإذا كانت الرحلة موجودة فيه، تعرض صفحة التصدير **فتح Google Earth** لتجدها في قائمته، أو **نسخة جديدة**. يحمل ملف KMZ رموزه ودليل ألوانه في داخله، فتظهر دون إنترنت.

### كيف يعمل

<div dir="ltr">

```mermaid
flowchart RL
    A["⁧GPS أو OBD-II⁩<br>⁧أو Android Auto⁩"] -- "السرعة" --> C["مرشح كالمان"]
    B["⁧مقياس التسارع⁩<br>⁧والجيروسكوب⁩"] -- "الحركة" --> C
    C --> D["⁧السرعة وقوة G⁩"]
```

</div>

### السلامة والخصوصية

- **لا تستخدم التطبيق أثناء القيادة.** جهّزه قبل الانطلاق، ودع أحد الركاب يتعامل مع الهاتف أثناء سير السيارة.
- **ثبّت الهاتف في حامل متين.** فالحامل المهتز يضيف أخطاء لا يستطيع التطبيق إزالتها بالكامل.
- **موقعك يبقى في هاتفك ما لم تصدّر رحلة.** يُستخدم لقراءة سرعة GPS، ولإظهار السيارة على خريطة التطبيق، ولحفظ مسار الرحلة وارتفاعها عندما تسجّلها فقط. ولا تُنزّل الخريطة شيئًا ولا ترسل شيئًا. وعندما تصدّر رحلة، يحصل التطبيق الذي تختاره على مسارها. وإذا اخترت خرائط Google، فتُرسَل إلى Google أماكن على طول الطريق، عددها 11 على الأكثر.
- **بياناتك على هاتفك.** تبقى السيارات المحفوظة، بما فيها رقم الهيكل وعنوان محوّل البلوتوث، في مساحة التخزين الخاصة بالتطبيق. تحتوي الرحلات المحفوظة على مسار السيارة، فتبقى في مساحة التطبيق الخاصة ولا تغادر الهاتف إلا إذا صدّرت إحداها. أما ملف البيانات الخام للحساسات فلا يحتوي على موقع أو رقم هيكل.
- **الإنترنت للتحديثات، وللتقارير إن شغّلتها.** عند كل تشغيل وكل 12 ساعة في الخلفية، يسأل التطبيق خادم التحديث عن أحدث إصدار، ولا يُنزّل التحديث إلا إذا ضغطت **تحديث**. لا ترسل هذه الطلبات أي بيانات حساسات أو موقع، لكن يمكن للخادم رؤية عنوان IP الخاص بك كما في أي طلب عبر الإنترنت.
- **تقارير الاستخدام متوقفة حتى تشغّلها.** تجد الخيار في الإعدادات ثم **الأدوات** ثم **ساعد في تحسين زخم**. وإذا شغّلتها، يصل إلى المطوّر بعد كل استخدام تقرير فيه طراز الهاتف، وإصدار أندرويد وإصدار التطبيق، ومدة فتح التطبيق، ومصدر السرعة ودقته، والمدة التي احتاجتها قراءة GPS وقوة G لتبدأ وعدد مرات انقطاعها، وهل اتصل محوّل OBD-II، وعدد الرحلات التي سجّلتها، ومكان الخلل إذا توقف التطبيق فجأة. يحمل التقرير رقمًا عشوائيًا، ولا يتضمن موقعك أو سرعتك أو قيم G أو سيارتك أبدًا. وتُحذف التقارير بعد 90 يومًا. وإذا أوقفت الخيار، حُذف الرقم وكل تقرير في الهاتف لم يُرسل بعد. والتقارير لمن بلغ 16 سنة أو أكثر فقط.
- **سياسة الخصوصية.** تجدها كاملةً في [PRIVACY.md](PRIVACY.md)، ويفتحها التطبيق من الإعدادات ثم **الأدوات** ثم **الخصوصية**.

### ما يجب معرفته

- جرى تشغيل التطبيق على ثلاثة هواتف بأنظمة أندرويد 11 و13 و17، وفي رحلات حقيقية قليلة، واجتازت حساباته الاختبارات على رحلات محاكاة. لكن لم تُقارَن دقته بعد بجهاز قياس مرجعي.
- السحب للبدء جديد في الإصدار 1.8.0. وقد جُرِّب على هاتف ثابت، ولم يُجرَّب بعد في رحلة حقيقية.
- الخريطة وخيارات التصدير الجديدة وعرض السرعة عند الانطلاق جديدة في الإصدار 1.7.0. وقد اختُبرت على رحلات مسجّلة ورحلات محاكاة، ولم تُختبر بعد في رحلة جديدة. وفي 10 تسجيلات قصيرة من رحلات حقيقية، كان الخطأ المعتاد في السرعة دون OBD-II نحو 2.3 كم/س مقارنة بسرعة السيارة نفسها، بعد أن كان 3.2 كم/س.
- لم يُجرَّب بعد فتح رحلة في خرائط Google أو OsmAnd أو Organic Maps على هاتف.
- في رحلة قصيرة، قرأ التطبيق السرعة ورقم الهيكل من سيارة حقيقية عبر محوّل OBD-II يعمل بتقنية Bluetooth LE. ولم تُجرَّب المحوّلات الكلاسيكية ولا Android Auto مع جهاز أو سيارة حقيقية.
- في رحلة حقيقية مدتها نحو 80 دقيقة، لاحظ التطبيق تحريك الهاتف في المرات التي فُحصت، وكانت قوة G الأمامية قريبة مما تدل عليه تغيرات سرعة GPS.
- في رحلة قصيرة مع محوّل OBD-II، وصلت سرعة السيارة نحو 6 مرات في الثانية. وكان فرق سرعة GPS عن سرعة السيارة 1.6 كم/س في المتوسط، لكنه بلغ 10.8 كم/س والسيارة واقفة.
- قد يعرض GPS سرعة صغيرة والسيارة واقفة، فتظهر تلك السرعة لبضع ثوانٍ قبل أن يلاحظ التطبيق التوقف. ويستعمل التطبيق اهتزاز السيارة لتصحيح ذلك بعد أن يتعلّم الفرق بوضوح. وفي رحلة مدتها 16 دقيقة، لم يعدّ السيارة واقفة وهي تسير قط.
- يحاول التطبيق أيضًا سماع سرعة العجلات التي تبثها بعض السيارات من تلقاء نفسها، ولا يستخدمها إلا بعد مطابقتها لسرعة السيارة. ولم تُسمع في السيارة التي جُرّب عليها.
- لا يستطيع Android Auto التمييز بين سيارتين من الطراز والسنة نفسيهما. أما OBD-II فيستطيع ذلك إذا كانت السيارة تشارك رقم هيكلها.
- فُتحت ملفات الرحلات في Google Earth على هاتف أندرويد بالعربية والإنجليزية، فظهرت كل الطبقات ودليل الألوان والبطاقات. وعلى الويب ظهر المسار والعلامات وجدار السرعة في الإصدارات السابقة، لكن بطاقات الدفعات القوية لا تُفتح أثناء الجولة هناك. ولم يُجرَّب ملف KMZ على الويب بعد، ولا جدار السرعة والجولة على الهاتف.
- الرحلات المحفوظة قبل الإصدار 1.6.2 تُفتح كما هي، لكن بلا ارتفاع ولا دقة GPS ولا مصدر للسرعة، لأنها لم تُسجَّل حينها.

<details>
<summary><b>السرعة من سيارتك</b></summary>

<br>

اختر المصدر من **مصدر السرعة** في الإعدادات.

- &rlm;**OBD-II:** تحتاج إلى محوّل ELM327 يعمل بالبلوتوث. أقرن المحوّل الكلاسيكي من إعدادات أندرويد، أو ابحث عن محوّل Bluetooth LE من داخل التطبيق، ثم اختره.
- &rlm;**Android Auto:** فعّل وضع المطوّر في Android Auto واسمح بخيار **Unknown sources**. أبقِ التطبيق مفتوحًا على شاشة السيارة وعلى هاتفك معًا. لا تشارك كل السيارات سرعتها.

تأتي قوة G دائمًا من حساسات الهاتف، أيًّا كان مصدر السرعة.

</details>

<details>
<summary><b>التطوير وملفات المشروع</b></summary>

<br>

تحتاج إلى [Android Studio](https://developer.android.com/studio) أو Android SDK مع المنصة 37. شغّل الاختبارات وابنِ التطبيق:

<div dir="ltr">

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

</div>

يُحفظ ملف APK في المجلد &lrm;`app/build/outputs/apk/debug/`&lrm;. لا تتضمن النسخ المبنية من المصدر تنبيهات التحديث.

| الملف | وظيفته |
|---|---|
| `core/TelemetryEngine.kt` | حساب السرعة وقوة G والمعايرة |
| `core/SpeedFilter.kt` | مرشح كالمان للسرعة |
| `core/ForwardLearner.kt` | تحديد اتجاه الأمام |
| `core/CarProfiles.kt` | السيارات المحفوظة والتعرف عليها |
| `core/CarTheme.kt` | ألوان المظهر والحفاظ على وضوحها |
| `core/Obd.kt` | بروتوكول OBD-II ورقم الهيكل |
| `core/SourceTiming.kt` | تأخر كل مصدر سرعة وخطأ عداد السرعة |
| `core/StillnessModel.kt` | اهتزاز السيارة واقفة وسائرة |
| `ObdLinks.kt` | الاتصال بالمحوّل بالبلوتوث الكلاسيكي وBluetooth LE |
| `car/SpeedCarAppService.kt` | شاشة Android Auto |
| `core/Road.kt` | طريق الرحلة والعلامات عليه |
| `core/TripExport.kt` | ملفات KMZ وGPX |
| `TelemetryScreen.kt` | لوحة العدادات |
| `MapScreen.kt` | الخريطة والرحلات المحفوظة والتصدير |
| `RoadMesh.kt` | رسم الطرق بسرعة تكفي لتتبع الإصبع |
| &lrm;`app/src/test/`&lrm; | الاختبارات |

</details>

### الترخيص

يمكن **للأفراد** استخدام زخم وتعديله ومشاركته مجانًا للأغراض الشخصية. **ولا يحق للشركات والمؤسسات استخدامه** بدون إذن كتابي، ويشمل ذلك العاملين لحسابهم الخاص والأعمال الفردية عند استخدامه في عملهم. ولا يجوز بيعه. راجع ملف [LICENSE](LICENSE) للاطلاع على الشروط كاملة، والنص الإنجليزي هو المعتمد.

بسبب هذه القيود، يُعد زخم مشروعًا متاح الشيفرة للاطلاع (source-available) وليس مفتوح المصدر بالمعنى المعروف. وتبقى المكونات الخارجية المضمنة فيه خاضعة لرخصها الخاصة، وهي مذكورة في [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

</div>

---

## English

**Zakhm** (زخم, meaning "momentum") is an Android app that shows your car's speed and G-force using your phone's sensors. It can also read speed from the car through an OBD-II adapter or Android Auto, and it draws the drives you record on a map of its own. No account and no ads.

<table>
<tr>
<td width="33%"><img src="docs/images/dashboard-en.png" alt="The dashboard: 97 km/h and the G-force circle"><p align="center"><b>Dashboard</b></p></td>
<td width="33%"><img src="docs/images/settings-en.png" alt="The settings page with its groups and icons"><p align="center"><b>Settings</b></p></td>
<td width="33%"><img src="docs/images/drives-en.png" alt="A drive on the app's map, coloured by speed, with the speed all along the road under it"><p align="center"><b>Map</b></p></td>
</tr>
</table>

<p align="center">These pictures are drawn from the app's own screens with sample readings and drives.</p>

### Features

<table>
<tr>
<td width="50%" valign="top"><b>Speed</b><br>In km/h or mph, combining GPS with the accelerometer to reduce lag.</td>
<td width="50%" valign="top"><b>G-force meter</b><br>Separates acceleration, braking and cornering, with peak values for each direction. Show it as the car's movement or as felt by the driver, and zoom the circle down to 0.5 G. Three styles: Circle, Ring, or Window, whose bands light on the side of the push like a racing car's onboard display, and the display stays steady instead of flickering with road bumps. Tap the gauge or the circle to fill the screen with it.</td>
</tr>
<tr>
<td valign="top"><b>Speed source</b><br>Phone GPS, an OBD-II adapter or Android Auto, switching to GPS if a car source stops.</td>
<td valign="top"><b>Saved cars</b><br>Each car keeps its own speed source, calibration and peak values.</td>
</tr>
<tr>
<td valign="top"><b>Car recognition</b><br>By VIN over OBD-II, by model over Android Auto, or by the car's own Bluetooth when the phone connects to it. The app also tries every saved car's adapter and recognises the car whose adapter answers. A known car loads automatically, and the app asks before saving a new one.</td>
<td valign="top"><b>Any mounting angle</b><br>The app works out which way is down and forward, and corrects for hills.</td>
</tr>
<tr>
<td valign="top"><b>Arabic and English</b><br>Right-to-left layout, with a language choice in settings on Android 13 or newer.</td>
<td valign="top"><b>Honest readings</b><br>Speed is marked as an estimate when GPS is lost, then hidden after a few seconds.</td>
</tr>
<tr>
<td valign="top"><b>The app's own map</b><br>Draws the roads of the drives you record, with no other streets and nothing to download. The road grows behind the car while you record. Open a saved drive to see it coloured by speed or G-force, with marks for launches, hard braking, turns, stops, top speed and lost GPS. Touch the road to read any place on it, or play the drive back.</td>
<td valign="top"><b>Export to other maps</b><br>Open a drive in Google Earth, as a route in Google Maps, or as a GPX track in apps such as OsmAnd and Organic Maps, or send the KMZ or GPX file. The KMZ is coloured by speed with a colour legend, and carries the marks, direction arrows, a timeline, a fly-along tour, a 3D wall that rises with the speed, and a path coloured by G-force.</td>
</tr>
<tr>
<td valign="top"><b>In-app updates</b><br>A notification when a new version is out, a verified one-tap download, and you approve the install.</td>
<td valign="top"><b>A theme for each car</b><br>Eight ready-made colours or your own. The theme switches with the car, and the numbers stay clear.</td>
</tr>
<tr>
<td valign="top"><b>Notices a moved phone</b><br>If the phone moves during a drive, the app notices and calibrates again instead of showing wrong readings.</td>
<td valign="top"><b>Phone in hand</b><br>When you hold the phone, G-force and peaks pause within a second, and come back once it's in the mount again.</td>
</tr>
<tr>
<td valign="top"><b>Learns each car</b><br>Measures how late OBD-II and GPS speeds are, how far off the speedometer reads, and how the car shakes parked and rolling, and keeps it per car. It also learns how accurate your phone's GPS really is, by comparing it with the car's speed.</td>
<td valign="top"><b>Faster OBD-II</b><br>Quicker requests and a high-priority Bluetooth LE link, so car speed arrives several times a second.</td>
</tr>
<tr>
<td valign="top"><b>Disconnect OBD-II</b><br>A settings button frees the adapter for another app, then connects again when you want.</td>
<td valign="top"><b>Tidy settings</b><br>Groups with icons that show their current value, each opening a full page, in two columns in landscape.</td>
</tr>
<tr>
<td valign="top"><b>How-to guide</b><br>Five short steps in settings: mounting, speed source, driving, full screen and saving drives.</td>
<td valign="top"><b>Drive mode</b><br>One of the buttons at the bottom of the screen. Only speed, G-force, status and the record button stay, at once and again after every 20 seconds untouched, and a touch brings the rest back. The record button is on the dashboard and in full screen.</td>
</tr>
<tr>
<td valign="top"><b>Faster calibration</b><br>The app finds which way is down from a few seconds of driving, without waiting for a stop. It compares a saved car's angle with what the phone feels before using it, and settles that angle at each stop. With Bluetooth off it shows a button to turn it on and waits quietly.</td>
<td valign="top"><b>Speed as you pull away</b><br>After a stop, a phone's GPS can keep saying 0 for a few seconds while the car already moves. The app feels the car pull away and shows the speed before GPS does, if the phone has a gyroscope.</td>
</tr>
</table>

### Quick start

**You need:** a phone with Android 8.0 or newer, GPS and an accelerometer. A gyroscope is recommended.

1. Download the latest `Zakhm-*.apk` from [Releases](https://github.com/alequab/Zakhm/releases/latest).
2. Open the file on your phone and allow installs from that source if Android asks.
3. Allow precise location when the app asks.

**First use:**

1. Fix the phone firmly in a mount while the car is parked.
2. Swipe on the screen to start speed and G-force, then leave the phone still for a few seconds. The app measures nothing before the swipe, so the phone moving in your hand doesn't count.
3. Wait outside until the GPS message clears.
4. Drive normally. The calibration message clears once you've sped up and slowed down a little, or turned both ways.

The app asks for the swipe again when you open it after more than 5 minutes away, or when you pick the phone up while the car stands still.

If you move the phone in its mount, the app will usually calibrate again by itself. You can also tap the settings icon, then **Tools**, then **Calibrate**.

To change the colours, open settings, then **Car**, then **Theme**.

**Saving a drive and seeing it on the map:**

1. Tap **Record** at the bottom of the screen. Keep the app open on screen while you drive: leaving it ends the recording. To see the road grow behind the car, tap **Map** before you set off.
2. When you arrive, tap **Stop recording** on the map, or the record button again on the dashboard. All your drives are in **Map**, under **Saved drives**.
3. Open a drive, then touch the road, or the bars under it, to read the speed and G-force at that place. The play button plays the drive back. Choose what the colours show with **Speed** and **G-force**: blue is the slowest or weakest, red the fastest or strongest.
4. Tap **Export to Google Earth or another map**, then choose where it goes:
   - **Google Earth:** it must be installed on the phone.
   - **Google Maps:** it can't open drive files, so it gets a route through up to 11 places along the road, and draws its own way between them.
   - **Another map app:** opens the drive as a GPX track, for example OsmAnd or Organic Maps.
   - **KMZ** and **GPX:** to send or save the file, to a computer for example.
5. In Google Earth, tap any marker to see its card, such as a 0–100 time, a braking distance or how long a stop was. Each layer is in the drive's list: **Launches**, **Stops**, **Distance posts**, **Direction**, **GPS signal lost** and **Weak GPS**.
6. To see the speed wall, turn on **Speed wall (3D)** in the drive's list, then tilt the view. To colour the path by G-force, turn on **Path by G-force**. To fly along the drive, play **Fly along the drive**.

Google Earth keeps every drive it opens, and won't open the same file twice. For a drive it already has, the export page offers **Open Google Earth**, to find it in its list, or **New copy**. A KMZ carries its own icons and colour legend, so they show without internet.

### How it works

```mermaid
flowchart LR
    A["GPS, OBD-II<br>or Android Auto"] -- "speed" --> C["Kalman filter"]
    B["Accelerometer<br>and gyroscope"] -- "motion" --> C
    C --> D["Speed<br>and G-force"]
```

### Safety and privacy

- **Don't use the app while driving.** Set it up before you leave, and let a passenger handle the phone while the car is moving.
- **Use a firm mount.** A shaky mount adds errors the app can't fully remove.
- **Your location stays on your phone unless you export a drive.** It's used to read GPS speed, to show the car on the app's map, and to save a drive's path and height only while you record one. The map downloads nothing and sends nothing. When you export a drive, the app you choose gets its path. If you choose Google Maps, up to 11 places along the road are sent to Google.
- **Your data stays on your phone.** Saved cars, including any VIN or Bluetooth adapter address, stay in the app's private storage. Saved drives hold the car's path, so they stay in the app's private storage and leave the phone only when you export one. The raw sensor data file contains no position or VIN.
- **Internet for updates, and for reports if you turn them on.** Each time it starts and every 12 hours in the background, the app asks an update server for the newest version, and only downloads it if you tap **Update**. These requests send no sensor or location data, though the server can see your IP address, as with any internet request.
- **Usage reports are off until you turn them on.** The choice is in settings, then **Tools**, then **Help improve Zakhm**. After each use, a report then goes to the developer with the phone's model, the Android and app versions, how long the app was open, the speed source and how exact it was, how long GPS and G-force took to start and how often they were lost, whether the OBD-II adapter connected, how many drives you recorded, and where the app crashed. It carries a random number, and never your location, speed, G values or car. Reports are deleted after 90 days. When you turn the choice off, the number and any report still waiting on the phone are deleted. Reports are only for people aged 16 or older.
- **Privacy policy.** The full text is in [PRIVACY.md](PRIVACY.md#english), and the app opens it from settings, then **Tools**, then **Privacy**.

### Good to know

- The app has run on three phones, with Android 11, 13 and 17, and on a few real drives, and its calculations pass tests on simulated drives. Its accuracy hasn't been compared with a reference instrument yet.
- The swipe to start is new in 1.8.0. It was tried on a phone at rest, not yet on a real drive.
- The map, the new export choices and the speed as you pull away are new in 1.7.0. They were tested on recorded and simulated drives, not yet on a new drive. In 10 short recordings from real drives, the usual speed error without OBD-II was about 2.3 km/h against the car's own speed, down from 3.2 km/h.
- Opening a drive in Google Maps, OsmAnd or Organic Maps hasn't been tried on a phone yet.
- On a short drive, the app read speed and the VIN from a real car through a Bluetooth LE OBD-II adapter. Classic adapters and Android Auto haven't been tried with a real device or car.
- On a real drive of about 80 minutes, the app noticed the moved phone in the cases checked, and forward G closely followed what GPS speed changes showed.
- On a short drive with an OBD-II adapter, car speed arrived about 6 times a second. GPS speed was 1.6 km/h off the car's on average, but up to 10.8 km/h while parked.
- GPS can report a small speed while the car is standing still, and that speed may show for a few seconds before the app notices the stop. The app uses the car's vibration to correct this once it has clearly learned the difference. On a 16-minute drive, it never took the moving car for parked.
- The app also listens for the wheel speeds some cars broadcast by themselves, and only uses them after they match the car's speed. They weren't heard on the car it was tried on.
- Android Auto can't tell two cars of the same model and year apart. OBD-II can, if the car shares its VIN.
- Drive files were opened in Google Earth on an Android phone, in Arabic and English, and every layer, the colour legend and the cards showed. On the web, earlier versions showed the path, markers and speed wall, but the hard-push cards don't open during the tour there. The KMZ hasn't been tried on the web yet, nor the speed wall and tour on the phone.
- Drives saved before version 1.6.2 open as before, but without height, GPS accuracy or speed source, since those weren't recorded then.

<details>
<summary><b>Speed from your car</b></summary>

<br>

Choose the source under **Speed source** in settings.

- **OBD-II:** you need a Bluetooth ELM327 adapter. Pair a classic adapter in Android's settings, or scan for a Bluetooth LE adapter in the app, then choose it.
- **Android Auto:** turn on Android Auto's developer mode and allow **Unknown sources**. Keep the app open on both the car screen and your phone. Not every car shares its speed.

G-force always comes from the phone's sensors, whichever speed source you use.

</details>

<details>
<summary><b>Development and project files</b></summary>

<br>

You need [Android Studio](https://developer.android.com/studio) or the Android SDK with platform 37. Run the tests and build the app:

```
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Builds from source don't include update alerts.

| File | Purpose |
|---|---|
| `core/TelemetryEngine.kt` | Speed, G-force and calibration calculations |
| `core/SpeedFilter.kt` | Kalman filter for speed |
| `core/ForwardLearner.kt` | Works out which way is forward |
| `core/CarProfiles.kt` | Saved cars and recognizing them |
| `core/CarTheme.kt` | Theme colours and keeping them readable |
| `core/Obd.kt` | OBD-II protocol and VIN reading |
| `core/SourceTiming.kt` | Each speed source's delay and the speedometer's error |
| `core/StillnessModel.kt` | The car's vibration when parked and rolling |
| `ObdLinks.kt` | Classic Bluetooth and Bluetooth LE adapter connections |
| `car/SpeedCarAppService.kt` | Android Auto screen |
| `core/Road.kt` | A drive's road and the marks along it |
| `core/TripExport.kt` | KMZ and GPX files |
| `TelemetryScreen.kt` | The dashboard |
| `MapScreen.kt` | The map, saved drives and export |
| `RoadMesh.kt` | Draws roads fast enough to follow a finger |
| `app/src/test/` | Tests |

</details>

### License

Zakhm is free for **individuals** to use, modify and share for personal purposes. **Companies and organizations may not use it** without written permission, including freelancers and one-person businesses using it for their work. It may not be sold. See [LICENSE](LICENSE) for the full terms.

Because of these limits, Zakhm is source-available rather than open source. The third-party components it includes keep their own licenses, listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
