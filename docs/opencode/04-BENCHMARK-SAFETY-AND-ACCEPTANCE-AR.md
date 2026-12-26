# بروتوكول Benchmark والسلامة ومعايير القبول

## 1. غرض البروتوكول

منع نسب التحسن أو التراجع إلى تغيير برمجي بينما السبب الحقيقي هو اختلاف الذاكرة أو Cache أو حالة الجهاز أو ترتيب التجارب.

يجب حفظ بيانات خام لكل تجربة. لا تعتمد على لقطة واحدة أو رقم tok/s من واجهة المستخدم وحده.

## 2. شرط الذاكرة قبل كل Runtime ثقيل

لا يبدأ تحميل Qwen3.6 أو أي GGUF ثقيل، ولا Benchmark أو runtime capture، إلا عندما يتحقق الشرطان معاً في نفس القراءة:

| الحقل | الحد الأدنى المطلوب |
|---|---:|
| MemAvailable | 12288 MiB |
| SwapFree | 5120 MiB |

استخدم قراءة للـ /proc/meminfo قبل الاختبار مباشرة. أعد القراءة عند تكرار الاختبار، لأن حالة الذاكرة تتغير.

إذا لم يتحقق أي شرط:

- لا تحمل المودل.
- لا تبدأ Benchmark قصيراً بحجة أنه خفيف.
- لا تحاول تعويض النقص بتقليل الشرط.
- لا تغيّر zram أو Swap ولا تحذف Cache النظام.
- أكمل التدقيق الساكن واختبارات وحدات صغيرة لا تحمّل GGUF فقط.

هذه بوابة حقيقية للاختبار، وليست قيمة مقترحة أو تحذيراً يمكن تجاهله.

## 3. أوامر تشخيص مسموحة للقراءة فقط

يمكن استخدام أوامر تشخيص بسيطة، مثل:

    grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo
    uname -a
    lscpu
    findmnt -T /home/a/models
    lsblk -o NAME,TYPE,SIZE,FSTYPE,MOUNTPOINTS,ROTA,MODEL

تحقق من مسار النموذج الفعلي بدلاً من افتراض /home/a/models إذا تغيّر المسار.

لا تستخدم أوامر تعديل النظام كجزء من التشخيص. لا تشغّل عمليات stress أو memory allocation كبيرة لقياس headroom.

## 4. ممنوعات السلامة

لا تستخدم أو تنفذ أي من الآتي:

- upstream/scripts/mem_guard.py بوضع تشغيل child.
- أي سكربت يقتل أو يوقف process عند نقص الذاكرة.
- kill أو pkill أو killall.
- systemctl restart/stop لتعطيل عمليات المستخدم.
- sync ثم echo 3 إلى /proc/sys/vm/drop_caches.
- swapon/swapoff أو تعديل zram.
- sysctl لتغيير vm.* أو vm.max_map_count.
- تغيير governor أو CPU affinity أو power profiles.
- إعادة تشغيل المحرك أو الجهاز تلقائياً.
- خفض حد MemAvailable أو SwapFree أعلاه.

السبب المحدد لعدم استخدام mem_guard.py: الكود الحالي يكتب Stop File ثم يرسل SIGTERM لمجموعة العملية التابعة، ويمكنه إرسال SIGKILL بعد timeout. كما أن حدوده الافتراضية 3584/3328/3072 MiB لا تطابق بوابة الذاكرة الخاصة بهذا الاختبار.

لا تحوّل حارس الذاكرة إلى مدير عمليات. المطلوب منه في هذه المهمة هو منع الاختبار قبل تشغيله، وتسجيل الحالة، ثم إنهاء محاولة الاختبار اختيارياً من دون قتل أي عملية أخرى؛ لكن لا تكتب أو تشغّل حارساً جديداً إذا لم تكن هناك حاجة فعلية له.

## 5. تثبيت Baseline

قبل أي مقارنة، سجل:

- Repository وbranch وGit SHA.
- اسم binary وbuild type وcompiler وcompiler version.
- هل المسار Linux CLI أم Android app.
- اسم ملف GGUF والـ SHA-256 والحجم.
- Architecture وquantization وlayer count وexpert count وexpert_used_count.
- عدد context tokens في بداية الاختبار ونهايته.
- KV K/V types الفعلية.
- compute threads وI/O lanes.
- Cache budget الفعلي بالـ MiB.
- dense weights mode.
- I/O backend الفعلي: POSIX أو io_uring أو غيرهما.
- حالة Overlap/Prefetch/MTP/Drop/Substitution.
- prompt ثابت، output token budget، sampler، thinking mode، seed.

لا تستخدم كلمة auto كأنها قيمة ثابتة؛ سجّل الحجم الذي اختاره فعلياً في كل run. إذا اختلف auto budget بين خليتين، فالتجربة لا تعزل المتغير الآخر.

## 6. مقاييس إلزامية

| المجال | الحقل |
|---|---|
| Startup | model load seconds، session init |
| Latency | time to first token |
| Prefill | input tokens/s، prefill seconds |
| Decode | decode tokens/s، per-token latency |
| Distribution | p50 وp95 وworst token latency |
| Expert | cache budget، cache hits، expert bytes read/token |
| I/O | read bytes، I/O seconds، I/O stall |
| Compute | compute seconds/token، CPU time |
| Management | cache management seconds |
| Memory | process RSS، anonymous/file RSS إن توفر |
| Kernel | major faults، minor faults، VmSwap |
| System | MemAvailable وSwapFree عند الدخول والخروج |
| Backend | selected backend وسبب fallback |
| Quality | complete output، task score، output length |

إذا كان حقل لا يمكن قياسه، سجّله Unknown. لا تضع 0.0 لتغطية نقص القياس.

تذكّر أن compute_ms قد يكون residual وليس زمناً حسابياً نقياً؛ ضغط zram أو معالجة page faults قد يظهر ضمنه. لا تصف النظام بأنه Compute-bound قبل فحص memory telemetry.

## 7. تصميم A/B

### 7.1 ما لا يتغير

في كل زوج baseline/variant ثبّت:

- المودل والـ SHA.
- نفس binary، أو وثّق commit الاختلاف بدقة عند مقارنة builds.
- نفس prompt.
- نفس prompt template.
- نفس context length وcontext occupancy.
- نفس n_predict.
- نفس sampler وseed وthinking.
- نفس KV types.
- نفس cache budget، ما لم تكن Cache هي المتغير المدروس.
- نفس compute threads وI/O lanes.
- نفس backend.
- نفس وضع O_DIRECT وdense weights.

### 7.2 متغير واحد

اختبر كل متغير منفرداً:

1. 2 مقابل 4 compute threads.
2. I/O lanes 1 مقابل 2 مقابل 4.
3. POSIX مقابل io_uring إذا كان كل منهما متاحاً ومتحققاً.
4. Overlap off مقابل on بعد إثبات أن hook يعمل.
5. Cache budget ثابت صغير/كافٍ/آمن، من دون تخمين قيم تتجاوز الذاكرة.
6. Prefill width أو ubatch منفصلاً عن Decode.
7. MTP منفصلاً عن كل الخيارات السابقة.
8. KV type منفصلاً عن كل الخيارات السابقة.

لا تجمع threads وlanes وcache وoverlap في خلية واحدة ثم تنسب النتيجة إلى أحدها.

### 7.3 عدد التشغيلات

- أجرِ عدة أزواج متبادلة في الترتيب (Baseline/Variant ثم Variant/Baseline) عندما يسمح شرط الذاكرة.
- استخدم على الأقل ثلاث مقارنات مستقلة كحد أدنى أولي؛ للنتائج القريبة أو المتذبذبة زد التكرار.
- اترك Cache warm-up مناسباً قبل حساب steady-state decode.
- يوصي بروتوكول المشروع الأصلي بمخرجات طويلة نسبياً، مثل 256 tokens، حتى لا يتم قياس مرحلة Cache cold فقط. لا تختصر الاختبار إلى 20 token ثم تعمم نتيجته.
- لا تستخدم مدة انتظار ثابتة وحدها لإثبات أن الجهاز عاد إلى baseline؛ اعتمد حالة المقاييس المسجلة.

إذا تعذر تكرار التشغيل بسبب بوابة الذاكرة أو زمن الاختبار، صِف النتيجة بأنها exploratory/inconclusive لا benchmark نهائياً.

## 8. شروط قبول تحسين الأداء

لا تجعل التغيير Default إلا إذا:

- كان اتجاه التحسن متكرراً في المقارنات المتبادلة.
- التحسن الوسيط في المقياس المستهدف لا يقل عن 5%.
- التحليل paired/Bootstrap المناسب لا يشير إلى أن النتيجة مجرد noise.
- لا يتدهور TTFT أو Prefill أو p95/worst token بصورة معتبرة.
- لا يرفع الذاكرة أو swap pressure إلى منطقة غير آمنة.
- لا يزيد management overhead حتى يبتلع مكسب I/O.
- لا يغير output/model quality إذا صُنّف Lossless.
- كل الاختبارات المطلوبة ناجحة.

إذا لم يتحقق ذلك، اترك الخيار على وضعه السابق أو opt-in وسجّل النتيجة Inconclusive.

## 9. الجودة في Benchmark منفصل

عند تغيير Approximate path، لا تكتفِ بـ tok/s.

احفظ:

- كل output كاملاً.
- exact prompts وإعدادات الجيل.
- task score والـ rubric.
- الاختلافات بين baseline وvariant.
- نسبة experts التي تم إسقاطها أو استبدالها.
- MTP acceptance/rejection.
- نوع KV الفعلي بعد fallback.

لا تعتبر ارتفاع دقة 15 سؤالاً دليلاً كافياً على عدم وجود تراجع صغير أو تراجع في مجالات أخرى.

## 10. تقرير التجربة

استخدم هذا الهيكل لكل تجربة:

    Experiment ID:
    Repository SHA:
    Binary / Build:
    Model / GGUF SHA:
    Platform:
    Baseline configuration:
    Variant:
    Single changed variable:
    Entry MemAvailable / SwapFree:
    Exit MemAvailable / SwapFree:
    Load time:
    TTFT:
    Prefill tok/s:
    Decode tok/s:
    p50 / p95:
    Cache hit / bytes per token:
    Compute / I/O / stall / management:
    RSS / VmSwap / faults:
    Quality result:
    Repetitions and order:
    Conclusion: Positive / Neutral / Negative / Inconclusive
    Remaining risks:

## 11. لا تخلط هذه النتائج

- سرعة تحميل المودل ليست سرعة Decode.
- زمن Prefill ليس زمن Decode.
- median token speed لا يساوي aggregate throughput دائماً.
- I/O bytes المنخفضة قد تنتج من إسقاط الخبراء لا من Cache أفضل.
- Compute residual قد يخفي كلفة zram.
- نتيجة Android لا تثبت نتيجة Linux.
- نتيجة Apple Silicon لا تثبت نتيجة Intel.
- نتيجة جهاز 8 أنوية لا تتنبأ بأداء جهاز 2C/4T.
- نتيجة MTP لا يجب أن تقارن byte-for-byte مع plain decode على نحو يتجاهل batch numerics.
- بناء ناجح لا يساوي تشغيل ناجح.
