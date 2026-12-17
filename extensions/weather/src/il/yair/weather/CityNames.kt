package il.yair.weather

/**
 * The towns of Israel's public transport timetable whose names the Statistics Bureau's list spells another way, in Hebrew
 * and English, each with its number there. 0: not a town but a regional council, a hospital or an industrial area, where a
 * stop belongs to the town nearest it. MORE: villages the list doesn't have. The same table My Journeys carries.
 */
internal object CityNames {
    val MORE = """100001|שערי תקווה|Sha'arei Tikva|32.12335|35.02622
100002|עץ אפרים|Etz Efraim|32.11908|35.04527
100003|מעלה שומרון|Ma'ale Shomron|32.17101|35.07391
100004|נירן|Niran|31.96689|35.45538
100005|מלכישוע|Malkishua|32.43890|35.41221
100006|שלומציון|Shlomtzion|32.10025|35.49238
100007|מצדה|Masada|31.31798|35.36459"""
    val NAMES = listOf(
        "petahtikva|7900 rishonletsiyon|8300 ashkelon|7100 modiinmakabimreut|1200 הרצליה|6400 hertsliya|6400 eilat|2600 raanana|8700 קריתגת|2630 kiriyatgat|2630 kfarsaba|6900 safed|8000 נהריה|9100 nahariya|9100 sderot|1031 קריתאתא|6800 kiryatata|6800 betarilit|3780 modiinilit|3797 bneibrak|6100 ofakim|31 migdalhaemek|874 pardeshanakarkur|7800 קריתשמונה|2800 kiryatshmona|2800 maaleadumim|3616 גולן|0 golan|0 acre|7600 umalfahm|2710 nestsiyona|7200 קריתטבעון|2300 kiryattivon|2300 yokneamilit|240 maghar|481 orakiva|1020 רמתהנגב|0 ramathanegev|0 mevaserettsiyon|1015 קריתביאליק|9500 kiryatbialik|9500 קריתמוצקין|8200 kiryatmotzkin|8200 קריתאונו|2620 kiryatono|2620 tiratcarmel|2100 skhnin|7500 daliatelcarmel|494 קריתים|9600 kiryatyam|9600 tayiba|2730 kafrkanna|509 beeryaacov|2530 caesarea|1167 tira|2720 zikhronyaakov|9300 מטהבנימין|0 matebinyamin|0 עמקיזרעאל|0 izreelvalley|0",
        "kafrkara|654 מטהיהודה|0 mateyehuda|0 מטהאשר|0 mateasher|0 קריתמלאכי|1034 kiryatmalakhi|1034 באקהאלערביה|6000 kfaryona|168 rekhassim|922 עמקהירדן|0 jordanvalley|0 ערבותהירדן|0 arvothayarden|0 kafrkasem|634 kadimatsoran|195 shlomi|812 בנישמעון|0 bneshimon|0 חבלאילות|0 heveleilot|0 jat|628 kfarvradim|1263 efrata|3650 usfiya|534 הגלילהעליון|0 uppergalilee|0 אשכול|0 eshkol|0 מרוםהגליל|0 meromhagalil|0 ksaifa|1059 iblin|529 חבלמודיעין|0 hevelmodiin|0 משגב|0 misgav|0 מרחבים|0 merhavim|0 דרוםהשרון|0 dromhasharon|0 עמקהמעיינות|0 betsheanvalley|0 עמקחפר|0 emekhefer|0 hatsorhaglilit|2034 תמר|0 tamar|0 פקיעין|536 pkiin|536 ganetikva|229 furaidis|537 baitjan|480 givatshmuel|681 הגלבוע|0 hagilboa|0 megido|586 kafrmanda|510 מעלהיוסף|0 maaleyosef|0",
        "hurfaish|496 arraba|531 ainmahel|532 כיסראסומיע|1296 qisrasmeaa|1296 katsrin|4100 מבואותהחרמון|0 mevoothahermon|0 kalansawa|638 lachish|24 mitsperamon|99 קריתעקרון|469 kiryatekron|469 גוליס|485 roshpina|26 biralmaksur|998 שדותנגב|0 sdotnegev|0 חוףהכרמל|0 carmelbeach|0 גושעציון|0 gushetzion|0 יואב|0 yoav|0 kaabiyatabashhajajra|978 rama|543 shagoor|516 beertuviya|155 חוףאשקלון|0 hofashkelon|0 kafryasif|507 tsurhadassa|1113 שערהנגב|0 shaarhanegev|0 imanuel|3660 jisrazzarka|541 kokhavyaakov|3779 הגלילהתחתון|0 lowergalilee|0 הרחברון|0 harhevron|0 זבולון|0 zevulun|0 דבוריה|489 karneshomron|3640 חבליבנה|0 hevelyavne|0 dairhanna|492 בוקעתא|4001 buqaata|4001 נחלשורק|0 nahalsorek|0 קריתארבע|3611 kiryatarba|3611 מגילותיםהמלח|0 megilotdeadsearegionalcouncil|0 שומרון|0 shomron|0 גדידהמכר|1292 judaidamaker|1292",
        "מפעלינחםהרטוב|0 nahamhartuvindustries|0 jaljulya|627 שבלי|0 shibli|0 nahaf|522 dairelasad|490 raina|542 elaboon|530 ביענה|483 beana|483 ramatyishai|122 evensapir|783 הערבההתיכונה|0 haaravahatichon|0 לבהשרון|0 levhasharon|0 אסייד|1359 alsiyid|1359 kdumim|3557 tifrach|709 kafrbara|633 maaleyiron|1327 lakiyya|1060 נמלתעופהבןגוריון|1748 bengurionairport|1748 alonmore|3579 basmah|1326 בועיינהנוגיידאת|482 buainanujaidat|482 bneayish|1066 גןרווה|0 ganrave|0 חוףהשרון|0 hofhasharon|0 miilya|518 ביתאריה|3652 betarye|3652 kfaradumim|3638 shaaretikva|100001 רומתהיב|997 rummatalheeb|997 masada|4203 kafrkama|508 hargilo|3603 גיש|487 jish|487 uzair|528 kfarhabad|696 מנשה|0 menashe|0 kfaryehoshua|140 יקנעם|241 yokneam|241 קריתיערים|1137 kiryatyearim|1137 טובאזנגריה|962 tubazangariya|962 חלמיש|3573 halamish|3573",
        "פארקתעשיותעמקחפר|0 heferindustries|0 bitsaron|234 birhadaja|1348 mashhad|520 nokdim|3726 ksalon|859 betyitshakshaarhefer|326 batsra|389 avnehefets|3793 tsurmoshe|276 dvora|146 כינרתמושבה|63 kineretmoshava|63 center|994 salama|1245 נאותחובב|0 ramathovav|0 bareket|2038 katzir|1243 ainkiniya|4502 כפרמיסר|512 kafrmisr|512 kfartavor|47 amka|708 matan|1315 פרדסיה|171 pardesiya|171 nitsaneoz|851 givatbrener|147 shtulim|763 מפעליברקן|0 barkanindustries|0 sdeeliezer|861 bethalevi|373 betyehosha|288 haniel|807 magal|375 netivhashayara|792 sheikhdanun|658 alonshvut|3604 mitspeyeriho|3576 mata|822 צפריה|594 tsafriya|594 ainalasad|546 nirtsvi|331 beerganim|1376 shfayim|232 kfarneter|316 shaarhaamakim|237 enyaakov|813 tekoa|3563 motsailit|208 ללאשיוךעירוני|0 matsliah|757 sdewarburg|284 kfarsirkin|249 lapid|1310 elkana|3560",
        "burgata|698 נין|523 nain|523 aminadav|779 ainnakuba|521 nirgalim|720 evenshmuel|400 revaha|2051 kedar|3781 kfarbarukh|132 yatsits|759 envered|157 bneyehuda|4015 אטייבה|497 tayibaeast|497 סולםשונם|526 soolamshonem|526 pkiinhahadasha|281 פוריהעילית|1313 poriyailit|1313 geshrhaziv|574 kfrahananya|1297 nevedaniel|3725 brakha|3710 kfartapuah|3572 gatrimon|128 tsuryitshak|1345 palmachim|597 ahissamakh|804 darijat|1349 nitsan|351 bethagadi|723 תלחי|0 telhay|0 ואדיחמאם|993 wadihamam|993 מגדלתפן|0 migdaltefen|0 tsuriel|774 dmedah|1317 שריגים|1114 sarigim|1114 mesilattsiyon|742 givatyeaarim|787 kfarvitkin|190 תעשיוןברלב|0 barlevindustrialzone|0 פארקתעשייהחבלמודיעים|0 hevelmodiinindustrialpark|0 azrikam|817 omalqataf|2024 shapiracenter|1098 bnedekalim|1368 מולדה|0 molada|0 קריתשדההתעופה|0 airportcity|0 sdeitzhak|2008 ganhashomron|225 amikam|773",
        "metser|648 kfarhassidima|112 mukaibla|635 kfarblum|357 פוריהנווהעובד|1105 poriyaneveoved|1105 betlehemhaglilit|430 ביריה|368 biriya|368 teneomarim|3743 psagot|3659 kfarhaoranim|3796 bekoa|864 kfarshmaryahu|267 havatselethasharon|235 betuziel|301 kidron|615 גדרות|0 gderot|0 bnetsiyon|418 sdehemed|2015 tsofit|198 kaokababuelheja|505 תרדיון|0 teradyon|0 bethilkiya|2033 etsefrayim|100002 tsipori|613 zrahya|818 אזורתעשייהאלוןהתבור|0 alonhatavorindustrialzone|0 kfarhayim|193 bnedraom|592 kfarhess|187 barkay|617 kfarhasidim|889 ahuzatbarak|1330 adirim|113 dovrat|407 kfarzetim|786 hispin|4005 זרעית|1130 zarit|1130 enhaemek|367 yuvalim|1226 gitit|3613 shaked|3649 bargiyora|823 neveilan|405 betyanay|200 נורדיה|447 nordiya|447 kfarmonash|387 kfarbinnun|2010 shavetsiyon|282 hila|1208 hanaton|1257 amatsya|23 komemiyut|766 תעשיותשערהנגב|0",
        "shaarhanegevindustrialcenter|0 mabuim|1080 hatsorashdod|406 פארקתעשיותקדמתגליל|0 lowergalileeidustrialpark|0 yakir|3647 קסראסיר|1347 kasrassir|1347 כפרחוואלד|1321 alkhwalidwest|1321 kur|1252 yinon|2011 segula|2046 tamraeast|547 tfahot|1214 אבוכףאוםבטין|0 abukefumbatin|0 omets|680 ganyoshiya|734 givathashlosha|870 kfarbialik|220 hoshaya|1186 neveativ|4303 prazon|2053 merhavyakibuts|66 abdon|892 mikhmanim|1202 tsurit|1221 mitspeaviv|1222 aloneaaba|429 rimonim|3565 susya|3756 aderet|1123 nevemichael|1071 machsiyah|776 קריתענבים|78 kiryatanavim|78 rinatya|616 kfartruman|673 neveyamin|686 raihaniyya|540 אילניה|49 ilaniya|49 מלכיה|596 malkiya|596 kfarsold|345 miishmarayalon|670 netsersereni|435 kfarmalal|98 gansorek|311 sdeuziyahu|739 nitsanbet|1419 מפעליכנות|0 kanotindustries|0 ביתשיקמה|747 betshikma|747 brosh|2060 patish|749 betkama|598 mavkiim|573",
        "yitshar|3749 shaveshomron|3571 נווהמדבר|0 nevemidbar|0 shalva|873 maagalim|1082 nirakiva|2048 bnereem|588 netserhazani|1372 rumana|539 suaaidhamriatribe|942 kfarshamay|605 אבועמרה|932 abuamratribe|932 hibattsiyon|219 sdotyam|327 ganshmuel|72 maisar|649 kfarpines|189 bethashita|242 kfarkish|388 oshrat|1256 alumot|330 hazorim|307 shtula|1045 גלעד|0 galed|0 elyakim|682 sdeyaakov|142 kaamana|1331 מרכזאזורימישגב|0 misgavregionalcenter|0 segev|917 kfarroshhanikra|579 veredyeriho|3639 hinanit|3643 karmetsur|3766 nahliel|3767 sdotmikha|27 grofit|1129 tsukeyam|1102 ביתחרות|877 kfaryedidya|233 חרות|162 kfarbilu|177 beerotyitshak|450 ganeyohanan|862 ספסופה|0 sufsufa|0 sdetrumot|2057 kfargiladi|76 maayanbaruch|416 margaliyot|843 kadarim|1211 kfarshmuel|743 mikveisrael|22 סתריה|610 sitria|610 nireliyahu|808 kfarmenahem|274",
        "mashabesade|421 talmeeliyahu|1051 behora|1136 dekel|1241 enhabsor|1240 aluma|1145 ranen|789 tsufin|3791 rechelim|3822 nofayalon|1333 klil|1183 shomrat|432 niretsyon|769 entsurim|622 helets|820 shibolim|865 klahim|414 tlamim|814 sdemoshe|18 kalanit|1229 amiad|385 ביתחוליםפורייה|0 poriyahospital|0 sdenahum|259 kfaryabetz|170 גבעתחביבה|0 givathaviva|0 enayala|687 kfargalim|427 batshlomo|33 kela|4024 hagoshrim|356 barak|141 heftsiva|90 kfargidon|106 sarona|292 ginosar|262 מפעליםאזורייםצמח|0 tsemachjordanvalleyindustries|0 פוריהכפרעבודה|1104 poriyakfaravoda|1104 ayelethashahar|77 matsuva|325 hakuts|1272 כמאנהמזרח|1331 kammanaeast|1331 kamon|1201 yodfat|1112 matat|1184 kfaretsyon|3488 roshtsurim|3602 nahalnegohot|3724 pnehever|3723 maalemikhmash|3651 hagay|3764 neveshalom|1259 enkeremagricultureschool|1056 tsafririm|1079 masada|100007 abutalul|1375",
        "מפעליצומתמלאכי|0 malakhijunctionindustries|0 יםהמלחבתימלון|0 deadseahotels|0 kfarharoe|217 yadhana|758 kanot|2006 תעשיוןחצב|0 hatsavindustrialzone|0 neveyam|312 abirim|1220 דליה|300 daliya|300 elkosh|603 tsivon|1213 sdenehemya|329 kfarharuv|4004 manara|347 dganyaalef|62 snir|1132 kidmattsvi|4025 ganot|836 ganhayim|239 neveyarak|858 ganeam|218 givathayimihud|2018 kfarharif|888 kfarsilver|107 timorim|163 hatserim|397 amioz|318 tseelim|413 שומריה|1265 shomriya|1265 brorhayil|428 zikim|584 תושיה|1083 tushiya|1083 givotbar|1344 brucheen|3744 gvat|133 elaryan|1316 afek|313 mitspenetofa|1190 telyitshak|287 makhul|1343 aynhawd|1320 ganshlomo|144 masuotyitshak|620 sdetsvi|2049 tekuma|665 kedma|392 otsem|32 elghazi|1339 benami|712 kfarmordekhay|764 kfarhahoresh|192 כינרתקבוצה|57 kineretkvutsa|57 avigdor|819",
        "הודיה|726 hodiya|726 tsurnatan|1148 תעשיוןראם|0 reemindustrialzone|0 kfarrut|1166 hamaapil|377 kfarglikson|310 enzivan|4503 ramattsvi|339 shadmotdvora|306 maozhayim|272 kfarrupin|295 shluhot|439 hukok|374 ashdotyaakovihud|199 ashdotyaakovmeuhad|188 kfarhitim|255 gornothgalil|1219 tsviya|1180 rakefet|1228 kalya|3601 bekaot|3612 mitspeshalem|3610 netivhagdud|3555 petsael|3615 carmel|3656 נעמי|3713 naomi|3713 nahalrotem|3782 tsora|567 tsova|465 ainrafa|514 hatseva|13 idan|1175 sapir|1176 kramim|1198 nevezohar|1057 tsofar|1150 שניליבנה|1287 shanilivne|1287 shoshanathaamakim|224 givatshapira|1077 maabarot|197 המרכזהאקדמירופין|897 midreshetrupin|897 givathayimmeuhad|173 ganetal|1371 horshim|355 mishmardavid|563 shdema|555 alonim|285 aloneyitshak|868 neveziv|1314 lapidot|1173 masada|263 telkatsir|719 afik|4301 kfarmasaryk|297 bethaemek|572",
        "neveur|590 keshet|4006 koranit|1179 meitsar|4019 alonehabashan|4017 mevohama|4204 תעשיוןצריפין|0 industrialzonetsrifin|0 kfardaniel|707 harutsim|1024 nitsanesinay|1280 kmehin|1291 כפררתמים|1260 sdeboker|885 shekef|1233 sdeavraham|1223 prigan|1231 כרמיה|768 carmiya|768 sdenitsan|1058 enhashlosha|676 gvulot|352 niryitshak|402 דבירה|849 dvira|849 gvaram|342 ניצנהקהילהחינוכית|1195 nitsanayouthvillage|1195 mefalsim|668 kfaraza|845 גת|340 גת|628 gat|340 shokeda|415 תראביןאצאנה|0 alsanatribe|0 neothakikar|1124 nevemivtach|827 barkan|3654 metsadotyehuda|3745 אזורתעסוקהמיתרים|0 metarimemploymentcenter|0 maskiyot|3785 מפעליםאזורייםהגלילהעליון|0 uppergalileeindustries|0 alonhagalil|1182 sdeeliyahu|304 tirattsvi|268 enhanetsiv|383 kfarhanasi|443 ganehadar|1103 gita|1206 ganemodiin|3823 nesamim|1143 tsrufa|612 encarmel|426 maayantsvi|290 מרכזמירב|0 meravcenter|0 hahotrim|434",
        "gevacarmel|683 betrimon|1162 benzakai|760 vardon|1133 kfaryehezkel|85 revaya|2016 nahalovnat|3786 rajar|4501 afikim|176 קריתחינוךשדותנגב|0 azataeducationcenter|0 kvutsatyavne|334 dganyabet|79 מרכזכח|0 koachcenter|0 neveharif|1279 ktora|1052 tlalim|1177 meami|1128 neveeitan|296 nitsanim|359 masad|1258 glilyam|346 קריתנטפים|3746 kiryatnetafim|3746 kfarwarburg|320 sdeyoav|293 kfaruriya|364 tslafon|796 nirisrael|699 yakum|417 betkeshet|365 hefetshayim|363 shlomitzion|100006",
    )

    val HEBREW = """6400|הרצליה
2630|קרית גת
9100|נהריה
6800|קרית אתא
2800|קרית שמונה
2300|קרית טבעון
9500|קרית ביאליק
8200|קרית מוצקין
2620|קרית אונו
9600|קרית ים
1034|קרית מלאכי
536|פקיעין
469|קרית עקרון
489|דבוריה
3611|קרית ארבע
1326|בסמ״ה
1066|בני עי״ש
997|רומת היב
487|ג'יש
696|כפר חב״ד
241|יקנעם
1137|קרית יערים
801|חמד
63|כינרת מושבה
171|פרדסיה
594|צפריה
523|נין
1313|פוריה עילית
3655|ניל״י
64|יד רמב״ם
1114|שריגים
368|ביריה
802|גבעת כ״ח
1130|זרעית
447|נורדיה
547|טמרה יזרעאל
4303|נווה אטי״ב
66|מרחביה קיבוץ
1222|מצפה אבי״ב
1067|דוב״ב
78|קרית ענבים
49|אילניה
596|מלכיה
98|כפר מל״ל
97|מרחביה מושב
11|ניר ח״ן
942|סואעד חמרייה
932|אבו עמרה
693|נתיב הל״ה
177|כפר ביל״ו
610|סתריה
207|גבעת ח״ן
2059|פעמי תש״ז
360|גבעת ניל״י
217|כפר הרא״ה
300|דליה
2018|גבעת חיים איחוד
888|כפר הרי״ף
1265|שומריה
1083|תושיה
2050|תלמי ביל״ו
57|כינרת קבוצה
726|הודיה
199|אשדות יעקב איחוד
188|אשדות יעקב מאוחד
3607|ייט״ב
173|גבעת חיים מאוחד
768|כרמיה
1195|ניצנה קהילה חינוכית
340|גת
383|עין הנצי״ב
580|כרם מהר״ל
3746|קרית נטפים"""

    /** The train stations, which the timetable gives no town, and the town each is in. */
    val STATIONS = "17000|1200 17002|1200 17004|4000 17008|4000 17010|4000 17012|7600 17014|9100 17016|4000 17018|4000 17020|4000 17022|53 17024|9800 17026|7800 17028|6500 17030|7400 17032|288 17034|6400 17036|5000 17038|5000 17040|6100 17042|7900 17044|7900 17046|5000 17048|6600 17050|6600 17052|6200 17054|6200 17056|696 17058|7000 17060|8500 17062|7000 17064|8400 17066|2530 17068|2660 17070|70 17072|7100 17074|2610 17076|3000 17078|3000 17080|2630 17082|9000 17084|9000 17086|2200 17088|1271 17090|1748 17092|6900 17094|2640 17096|2660 17098|8300 17100|9700 17102|8300 17104|5000 17106|1031 17108|246 17109|31 17110|140 17111|9200 17112|7700 17113|132 17114|7400 17115|1139 17116|785 17117|8200 17118|3000 17119|1034 17120|28 17121|8700 17122|8700 17123|4000 2643|1224 2647|1309 2649|1304 2650|8500 2651|8300 2652|2730 2653|6500"
}
