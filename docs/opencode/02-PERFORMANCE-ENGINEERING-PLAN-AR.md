# الخطة الهندسية لتحسين الأداء — BigMoeOnEdge+

## 1. مبدأ العمل

أداء MoE لا يتحدد بعدد المعاملات النشطة وحده. في كل Token قد يمر التنفيذ على عدة طبقات MoE، ويختار Router مجموعة Experts؛ وإذا لم تكن أوزانها في الذاكرة، يحتاج المحرك إلى قراءتها من التخزين. لذلك يجب أن نفصل زمن التوليد إلى:

- وقت الحساب الفعلي.
- وقت قراءة Expert Weights.
- وقت الانتظار أو Stalls.
- كلفة إدارة Cache.
- كلفة الذاكرة المضغوطة أو Swap.
- وقت معالجة الـ Prompt بشكل مستقل عن Decode.

أي تغيير لا يحدد أي حد من هذه الحدود يستهدفه هو تخمين وليس تحسيناً هندسياً.

## 2. مسارا التنفيذ

| المسار | ملفات العمل الأساسية | حدود النقل |
|---|---|---|
| Linux/CLI/Desktop | upstream/core/ وupstream/cli/ وupstream/scripts/ | مناسب لتدقيق CachyOS وx86_64 إذا كان هذا هو binary المستخدم |
| Android | app/src/main/cpp/core/ وapp/src/main/cpp/third_party/llama.cpp/ وapp/src/main/java/ | يتطلب NDK/SDK وجهاز Android للتحقق من Runtime |
| تكامل التطبيق | JNI وKotlin وCompose وRoom وDataStore | لا تنقل تغييرات CLI أو planner إلى هنا بلا تصميم API واختبارات |

تأكد من مسار التشغيل الفعلي قبل اختيار الملفات. لا تستخدم أرقام Linux CLI كأنها قياسات لتطبيق Android.

## 3. جدول الأولويات

| الأولوية | المجال | الإجراء | شرط السماح بالتعديل |
|---|---|---|---|
| P0 | Baseline | تحديد binary وcommit وGGUF والـ flags | قبل أي تعديل |
| P0 | Telemetry | تصحيح تعريف compute/I/O/stall/management والذاكرة | يجب أن تكون الحقول قابلة لإعادة الحساب |
| P0 | Memory | حساب working set وheadroom وcache budget | لا أرقام افتراضية غير موثقة |
| P1 | Expert Streaming | تدقيق Expert Layout وقراءات الخبراء وعمر Buffer | اجتياز اختبارات file-reader وexpert-layout |
| P1 | I/O Backend | التحقق من io_uring أو POSIX فعلياً | إثبات اختيار المسار في build وruntime |
| P1 | Overlap | إصلاح hook والتداخل بين I/O والحساب | قياس انخفاض stall وعدم تغير الحساب |
| P1 | CPU | ضبط compute threads وkernels | A/B متحكم به على CPU نفسه |
| P2 | Prefill | تحسين batch/ubatch أو device prefill | لا يخلط زمن Prefill بزمن Decode |
| P2 | KV | دراسة KV quantization أو reuse/checkpoints | تحليل أثر الذاكرة والجودة مستقلاً |
| P3 | Speculation | MTP أو DSpark | دليل قبول وتكلفة على Qwen3.6 نفسه |
| P3 | Lossy routing | Drop/substitution/top-k | لا تفعيل افتراضي من دون تقييم جودة كافٍ |

## 4. Expert Cache وMemory Placement

### 4.1 ما يجب احتسابه

يجب أن يملك التخطيط جدولاً صريحاً للقيم التالية، مع وحدة موحدة (bytes داخلياً ثم MiB للعرض):

- حجم Expert tensors الكلي.
- حجم الـ Experts التي يطلبها Token واحد حسب routing trace أو تحليل بنيوي.
- Token-cycle working set.
- حجم Dense weights المقيمة فعلياً.
- KV Cache حسب هندسة المودل وطول Context وK/V quantization.
- Compute buffers حسب أوسع graph/ubatch.
- Prompt checkpoints أو recurrent state.
- ذاكرة الـ backend والـ scratch.
- مقدار headroom للنظام.
- الذاكرة التي يقيسها النظام والعملية.

لا تجمع قيمة Unknown إلى الميزانية وكأنها صفر. سجّل Known/Unknown لكل مصدر.

### 4.2 سياسة Cache

- إذا كان المودل وWorking Set كاملاً يناسبان الذاكرة، افحص مسار Resident/Mmap مع قياس ضغط الذاكرة.
- إذا كان المودل أكبر من RAM، افحص Streaming بوصفه المسار المرجح.
- Cache أقل من دورة Token قد لا يعطي hit rate مفيداً؛ لا تخصصه لمجرد أنه أكبر من صفر.
- حجم Cache المثالي مرتبط بالـ Routing locality وتكرار Experts في الأسئلة، وليس بنسبة ثابتة من RAM.
- لا تجعل MemAvailable وحده سقفاً نهائياً؛ قد يشمل صفحات file-backed قابلة للاسترجاع، ومنها صفحات المودل نفسه.
- أي auto-sizing يجب أن يراعي headroom وcompute/KV buffers والذاكرة المحجوزة، ويُظهر أسباب القرار.
- تجنب Cache Governor متغيراً في كل Token ما لم تثبت فائدة صافية بعد احتساب كلفة القرارات وإعادة جلب البيانات.

### 4.3 ما الذي لا يُنقل مباشرة

المشروع الأصلي يشرح أن Expert Cache صغيراً جداً قد يهبط إلى hit rate صفر، وأن Cache كبيراً قد يضغط على Dense weights ويؤدي إلى reclaim. لكنه يوضح أيضاً أن auto-cache قد يبالغ بسبب طبيعة MemAvailable. لذلك لا تنقل قيمة Cache من هاتف 12 GB أو Mac 16 GB إلى لابتوب Intel 16 GB.

## 5. Dense weights

- للمودل الذي يتجاوز RAM، احتفظ بـ anon كخط أساس عند دعم هذا المسار، ثم راقب dense_resident_frac وVmSwap وfaults.
- لا تستخدم mmap-only كإعداد إنتاجي من دون إثبات أن reclaim/refault لا يسيطر على زمن التوليد.
- أي Pinning له كلفة ذاكرة وقد يزيح الـ Cache؛ لا تفترض أنه أفضل.
- ahwb هو مسار Android Hardware Buffer، ولا يجوز إسقاط نتيجة Android عليه باعتبارها نتيجة Linux x86_64.
- إذا قورنت anon وpinned، فافصل compute time الظاهري عن ضغط zram/Swap؛ لأن residual compute قد يخفي كلفة فك ضغط الصفحات.

## 6. I/O وقراءة الخبراء

### 6.1 io_uring

يوجد في upstream/ مسار io_uring تجريبي، مرتبط بملفات مثل:

- upstream/core/src/io/io_uring_reader.cpp
- upstream/core/src/io/async_io.h
- upstream/core/src/io/posix_reader.cpp
- upstream/core/src/io/file_reader.cpp
- upstream/core/src/io/pending_ledger.h
- upstream/core/src/io/quarantine_manager.h
- upstream/core/src/io/quarantine_runtime.cpp

ملف io_uring_reader.cpp محمي بشروط Linux وعدم Android ووجود BMOE_HAVE_IO_URING. وجوده لا يعني أن الـ binary بُني معه. يجب تتبع CMake وتعريفات compile ونتيجة factory والـ log الفعلي.

### 6.2 شروط صحة Async I/O

افحص هذه الحالات منفصلة:

- submit كامل.
- partial submit.
- negative/ambiguous submit.
- completion أقصر من المطلوب.
- EINTR.
- فشل wait أو cancel.
- EOF أو shard مقطوع.
- close أثناء طلبات معلقة.
- تزامن عدة lanes.
- عدم إعادة استعمال bounce buffer قبل اكتمال القراءة.
- الاحتفاظ بموارد ring/buffer التي قد يظل Kernel يستخدمها.

وجود quarantine في التصميم مقصود لحماية الذاكرة؛ لا تحذف أو تخفف هذه الحماية لمجرد تقليل RSS.

### 6.3 O_DIRECT

- تحقق من alignment الخاص بالـ filesystem والـ device.
- قارن قراءة مباشرة بقراءة buffered عند الحاجة للتحقق من صحة البيانات.
- احتفظ بالـ buffered fallback عند رفض O_DIRECT أو عدم موثوقية التخزين.
- تحقق أن metrics تسجل هل O_DIRECT فعّال فعلاً؛ لا تستنتج ذلك من flag الطلب وحده.
- لا تنفذ drop_caches أو تغييرات system-wide حتى تصنع benchmark بارداً.

### 6.4 Overlap

يكون Overlap مفيداً فقط عندما يستطيع I/O أن يتداخل مع عمل CPU فعلي. يجب أن يثبت القياس:

- انخفض stall time.
- لم ترتفع management overhead بما يمحو المكسب.
- لم يحدث تنافس أشد على DRAM.
- بقي عدد الخبراء والعمليات الرياضية كما هو.
- بقيت نتائج المسار Streaming متكافئة مع المرجع Resident وفق الاختبارات المتاحة.

في محرك Android، توجد ملاحظة تاريخية عن expert-ready hook: كان lookup يرجع null بسبب غياب تسجيله في CPU backend proc-address table في خط 0.7.1 المستقر، ثم أضيف التسجيل في الخط التجريبي. لا تفترض أن الإصلاح موجود في الـ binary الحالي؛ راجع المصدر والبناء والـ runtime.

## 7. CPU والـ Kernels

الجهاز المرجعي 2C/4T، لذلك البداية المنطقية تكون بمقارنة 2 و4 compute threads لا 8 أو 16.

تحقق من:

- AVX2/SSE4.2 والتعريفات المستخدمة وقت البناء.
- اختيار CPU backend الفعلي.
- Q4_K_M GEMV/MATMUL kernels المستخدمة.
- حجم العمل الذي يتوازى فعلاً في Decode.
- هل bottleneck هو compute، أم DRAM bandwidth، أم storage I/O؟
- هل زيادة threads ترفع CPU time بلا خفض wall time؟
- هل القراءة والـ compute يتنافسان على نفس DRAM bandwidth؟

لا تضف kernel مخصصاً أو تعليمات CPU جديدة قبل وجود profile يحدد العملية المسيطرة واختبار صحة عددية لها.

### Intel HD 620

تعامل معها باعتبارها Integrated GPU بذاكرة مشتركة، لا كأن لديها VRAM مستقلة. خط baseline على CPU. لا تنقل طبقات أو prefill إلى GPU إلا إذا:

- backend متاح فعلاً في الـ binary.
- probe ينجح.
- زمن Prefill يتحسن بقياس حقيقي.
- ذاكرة الجهاز لا تقلص Expert Cache أو Resident Set بطريقة تجعل Decode أسوأ.
- يمكن إيقاف المسار والعودة إلى CPU دون تغيير الحساب.

## 8. Prefill وDecode

لا تخلط بينهما:

- Prefill: يعتمد على عدد prompt tokens وbatch/ubatch وبناء graph.
- Decode: غالباً خطوة token واحدة في كل مرة؛ يتأثر بكلفة الخبراء وذاكرة الوصول.
- TTFT: يجمع تحميل المودل/التهيئة وPrefill وأحياناً زمن الانتظار الأول.
- Total wall time: يتأثر بعدد tokens الناتجة والتفكير والأدوات.

تغيير ubatch قد يقلل compute-buffer reservation ويحرر RAM للـ Cache، لكنه قد يبطئ Prefill. لا تصف ذلك بأنه تحسين Decode من دون قياس مستقل.

Prompt checkpoints قد تفيد المحادثات الهجينة عند إعادة تحرير prompt قديم، لكنها لا تضمن تسريع كل رسالة عادية، وقد تستهلك مساحة إضافية.

## 9. Hot-path في التطبيق

سبق أن وثقت ملفات الأداء تغييرات لتقليل نسخ النص الكامل عند كل JNI delta، وتجميع كتابة CSV، وإيقاف memory snapshots عندما لا تكون metrics مفعّلة، وتخفيف progress events. لا تكرر هذه التغييرات دون التأكد من الحالة الحالية.

أي تعديل Kotlin/JNI يجب أن يحافظ على:

- وصول النص والـ reasoning كما هو وبالترتيب الصحيح.
- عدم إسقاط أو تأخير Tool calls.
- عدم تغيير Stop strings أو token accounting.
- عدم كسر cancellation أو session teardown.
- عدم إضافة ضغط coroutine/UI على Decode thread.

## 10. النتائج التي يجب تقديمها

لكل تغيير سجّل:

- المشكلة المحددة.
- المسار والملف والدالة.
- الدليل من القياسات أو test reproducer.
- التعديل.
- الاختبارات.
- المقارنة قبل/بعد إن أمكن.
- ما بقي مجهولاً.
- هل التغيير Lossless أو Approximate.
- هل ينطبق على Linux أم Android أم كليهما.

لا تدمج تحسيناً افتراضياً إذا كانت النتيجة غير حاسمة.
