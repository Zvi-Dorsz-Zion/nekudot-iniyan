# -*- coding: utf-8 -*-
"""Unified Hebrew taxonomy: group -> category -> (optional) sub-category.

Raw categories of the sources (2,700+ English slugs, Wikidata ids, OSM tags) are mapped into ~90 Hebrew categories.
Nothing here invents facts about a business: it only translates / classifies what the source record already says
(or what the record's own NAME says, for institutional sources that use one generic category).
"""
import re

GROUPS = [  # (name, icon)
    ('אוכל ומשקאות', 'restaurant'), ('קניות', 'store'), ('דת וקהילה', 'temple'), ('חינוך', 'graduation'),
    ('בריאות', 'medical'), ('שירותים מקצועיים', 'briefcase'), ('בית ובעלי מקצוע', 'wrench'),
    ('רכב ותחבורה', 'car'), ('יופי וטיפוח', 'scissors'), ('אירועים ופנאי', 'party'),
    ('שירותי ציבור', 'landmark'), ('תעשייה ומסחר', 'factory'), ('שונות', 'pin'),
]

CATS = {}   # category -> (group, icon)
for _g, _items in [
    ('אוכל ומשקאות', 'מסעדות:restaurant פיצריות:pizza מזון_מהיר_ופלאפל:fastfood מאפיות_ולחם:bakery בתי_קפה:coffee '
                     'גלידריות_וקינוחים:icecream סופרמרקטים_ומכולות:cart קצביות_ודגים:meat ירקות_ופירות:produce '
                     'מעדניות_ומזון_מיוחד:deli ממתקים_ופיצוחים:candy קייטרינג_ואוכל_מוכן:catering'),
    ('קניות', 'ביגוד_ואופנה:shirt נעליים_ותיקים:shoe תכשיטים_ושעונים:gem ספרים_וכלי_קודש:book חשמל_ואלקטרוניקה:plug '
              'סלולר_ותיקונים:phone מחשבים_וציוד_משרדי:laptop רהיטים_ועיצוב_הבית:sofa פרחים_ומתנות:gift '
              'צעצועים_ותינוקות:toy חומרי_בניין_וכלי_עבודה:tools חיות_מחמד:paw ספורט_ואופניים:bike '
              'מרכזי_קניות_וכלבו:mall חנויות_מיוחדות:store'),
    ('דת וקהילה', 'בתי_כנסת:temple ישיבות_וכוללים:book-open גמ"חים_וארגוני_חסד:heart מוסדות_דת_וקהילה:users '
                  'בתי_עלמין_והלוויות:leaf'),
    ('חינוך', 'גני_ילדים:smile בתי_ספר:pencil תלמודי_תורה_וחדרים:book-open מכללות_והכשרה_מקצועית:graduation '
              'חוגים_והעשרה:music לימוד_נהיגה:car ספריות:book חינוך_והדרכה:graduation'),
    ('בריאות', 'רופאים_ומרפאות:medical רופאי_שיניים:tooth בתי_חולים:hospital קופות_חולים:medical בתי_מרקחת:pill '
               'אופטיקה:eye טיפולים_ופיזיותרפיה:pulse בריאות_הנפש:pulse רפואה_משלימה:leaf מעבדות_ובדיקות:flask '
               'וטרינרים:paw ציוד_רפואי:medical'),
    ('שירותים מקצועיים', 'עורכי_דין:scales רואי_חשבון_וייעוץ_פיננסי:calc נדל"ן_ותיווך:home ביטוח:shield '
                         'בנקים_וכספים:bank הדפסה_ופרסום:printer תוכנה_והייטק:code הנדסה_ואדריכלות:ruler '
                         'עיצוב_וצילום:camera שירותי_משרד_ועסקים:briefcase'),
    ('בית ובעלי מקצוע', 'חשמל_ותאורה:bolt אינסטלציה:droplet נגרות_ושיפוצים:hammer קבלנים_ובנייה:hammer '
                        'מיזוג_אוויר:snow מנעולנים_ואבטחה:lock ניקיון_וגינון:broom חלונות_ואלומיניום:window '
                        'בעלי_מקצוע_ושירותי_בית:wrench'),
    ('רכב ותחבורה', 'מוסכים_וחלפים:car סוכנויות_ורכב_משומש:car תחנות_דלק:fuel שטיפת_רכב_וצמיגים:droplet '
                    'השכרת_רכב_ומוניות:car אופנועים:bike חניונים:parking תחבורה_ציבורית:bus'),
    ('יופי וטיפוח', 'מספרות_וסלוני_יופי:scissors קוסמטיקה_וטיפוח:sparkle ספא_ועיסוי:flower פאות:sparkle'),
    ('אירועים ופנאי', 'אולמות_ואירועים:party הפקות_אירועים_וצילום:camera פארקים_וטבע:tree ספורט_וכושר:dumbbell '
                      'תרבות_ומוזיאונים:museum מלונות_ואירוח:bed נסיעות_וטיולים:plane בילוי_ופנאי:ticket'),
    ('שירותי ציבור', 'רשויות_ומוסדות_ממשלתיים:landmark דואר_ושליחויות:mail משטרה_והצלה:shield ארגונים_ועמותות:users'),
    ('תעשייה ומסחר', 'מפעלים_ותעשייה:factory סיטונאות_ומחסנים:package הובלות_ולוגיסטיקה:truck '
                     'ציוד_תעשייתי_וחקלאות:tools'),
    ('שונות', 'שונות:pin'),
]:
    for _it in _items.split():
        _n, _i = _it.rsplit(':', 1)
        CATS[_n.replace('_', ' ')] = (_g, _i)

# categories whose presence is especially relevant for the Haredi public -> static ranking boost
HAREDI_BOOST = {
    'בתי כנסת': .30, 'ישיבות וכוללים': .30, 'תלמודי תורה וחדרים': .20, 'גמ"חים וארגוני חסד': .25,
    'ספרים וכלי קודש': .25, 'פאות': .20, 'מוסדות דת וקהילה': .08, 'קופות חולים': .10, 'בתי מרקחת': .05,
    'אולמות ואירועים': .05, 'מאפיות ולחם': .05, 'סופרמרקטים ומכולות': .05, 'בתי עלמין והלוויות': .05,
}

# ---------------------------------------------------------------------------------------------------------------
# raw leaf slug  ->  category (+ optional sub-category after '=')
# ---------------------------------------------------------------------------------------------------------------
LEAF_TEXT = """
מסעדות :: restaurant; eat_and_drink; dining_and_drinking; food; q11707; asian_restaurant=מסעדה אסייתית; italian_restaurant=מסעדה איטלקית; middle_eastern_restaurant=מסעדה מזרחית; mediterranean_restaurant=מסעדה ים־תיכונית; sushi_restaurant=סושי; burger_restaurant=המבורגרים; bbq_joint=גריל; barbecue_restaurant=גריל; kosher_restaurant=מסעדה כשרה; jewish_restaurant=מסעדה יהודית; israeli_restaurant=מסעדה ישראלית; american_restaurant=מסעדה אמריקאית; french_restaurant=מסעדה צרפתית; seafood_restaurant=דגים ופירות ים; thai_restaurant=מסעדה תאילנדית; japanese_restaurant=מסעדה יפנית; chinese_restaurant=מסעדה סינית; mexican_restaurant=מסעדה מקסיקנית; indian_restaurant=מסעדה הודית; moroccan_restaurant=מסעדה מרוקאית; ethiopian_restaurant=מסעדה אתיופית; turkish_restaurant=מסעדה טורקית; greek_restaurant=מסעדה יוונית; russian_restaurant=מסעדה רוסית; eastern_european_restaurant=מסעדה מזרח־אירופאית; african_restaurant=מסעדה אפריקאית; arabian_restaurant=מסעדה ערבית; vegan_and_vegetarian_restaurant=צמחונית וטבעונית; vegetarian_restaurant=צמחונית; buffet_restaurant=בופה; chicken_restaurant=עוף; bar_and_grill_restaurant=גריל; comfort_food_restaurant=אוכל ביתי; steakhouse=סטייקהאוס; breakfast_and_brunch_restaurant=ארוחות בוקר; breakfast_spot=ארוחות בוקר; theme_restaurant=מסעדת נושא; fine_dining=מסעדת שף; kebab_restaurant=קבב; south_american_restaurant=דרום־אמריקאית; tapas_restaurant=טאפאס; bistro=ביסטרו; salad_restaurant=סלטים; salad_bar=סלטים; soup_spot=מרקים; creperie=קרפים; cafeteria=קפיטריה; food_court=מתחם אוכל; restaurants
פיצריות :: pizza_restaurant; pizzeria; pizza; pizza_place
מזון מהיר ופלאפל :: fast_food; fast_food_restaurant; falafel_restaurant=פלאפל; shawarma_restaurant=שווארמה; burger_joint=המבורגרים; sandwich_spot=כריכים; sandwich_shop=כריכים; snack_place=חטיפים; fish_and_chips_shop=פיש אנד צ'יפס; hot_dog_joint=נקניקיות; fried_chicken_joint=עוף מטוגן; food_stand=דוכן אוכל; food_truck=משאית אוכל
מאפיות ולחם :: bakery; bakery_shop; bagel_shop=בייגלה; cupcake_shop=קאפקייקס; patisserie=קונדיטוריה; pastry_shop=קונדיטוריה
בתי קפה :: cafe; café; coffee_shop; cafe,_coffee,_and_tea_house; coffee_roasters=קלייה; q30022; tea_room=בית תה; smoothie_juice_bar=שייקים ומיצים; juice_bar=מיצים; internet_cafe=אינטרנט קפה
גלידריות וקינוחים :: ice_cream_shop; ice_cream_parlor; ice_cream; gelato=ג'לאטו; frozen_yoghurt_shop=יוגורט קפוא; desserts=קינוחים; dessert_shop=קינוחים
סופרמרקטים ומכולות :: supermarket; grocery_store=מכולת; convenience_store=מינימרקט; convenience=מינימרקט; superstore; specialty_grocery_store=מכולת מיוחדת; organic_grocery_store=אורגני; food_and_beverage_retail
קצביות ודגים :: butcher_shop=קצביה; butcher=קצביה; meat_wholesaler=קצביה; fishmonger=דגים; meat_shop=קצביה
ירקות ופירות :: fruits_and_vegetables; greengrocer; fruit_and_vegetable_store; farmers_market=שוק; market=שוק; flea_market=שוק פשפשים
מעדניות ומזון מיוחד :: delicatessen=מעדניה; gourmet_store=מעדנים; cheese_shop=גבינות; health_food_store=מזון בריאות; herbs_and_spices_store=תבלינים; vitamins_and_supplements=ויטמינים ותוספים; wine_store=יינות; liquor_store=יינות ומשקאות; alcohol=יינות ומשקאות; winery=יקב
ממתקים ופיצוחים :: candy_store; chocolatier=שוקולד
קייטרינג ואוכל מוכן :: caterer; catering; personal_chef=שף פרטי; food_delivery_service=משלוחי אוכל; food_beverage_service_distribution=הפצת מזון
ביגוד ואופנה :: clothing_store; clothes; fashion; womens_clothing_store=ביגוד נשים; women's_store=ביגוד נשים; lingerie_store=ביגוד נשים; mens_clothing_store=ביגוד גברים; men's_store=ביגוד גברים; childrens_clothing_store=ביגוד ילדים; children's_clothing_store=ביגוד ילדים; bridal_shop=שמלות כלה; bridal_store=שמלות כלה; boutique=בוטיק; fashion_accessories_store=אקססוריז; swimwear_store=בגדי ים; sports_wear=ביגוד ספורט; hat_shop=כובעים; formal_wear_store=ביגוד לאירועים; thrift_store=יד שנייה; vintage_and_thrift_store=יד שנייה; sewing_and_alterations=תפירה ותיקונים; fabric_store=בדים; clothing; apparel
נעליים ותיקים :: shoe_store; shoes; shoe_repair=תיקון נעליים; luggage_store=מזוודות ותיקים
תכשיטים ושעונים :: jewelry_store; jewelry; jewelry_and_watches; jewelry_and_watches_manufacturer=יצרן תכשיטים; b2b_jewelers=תכשיטנים; watch_store=שעונים
ספרים וכלי קודש :: bookstore=חנות ספרים; books=חנות ספרים; religious_items=כלי קודש; judaica=יודאיקה
חשמל ואלקטרוניקה :: electronics; electronics_store; appliance_store=מוצרי חשמל; appliances=מוצרי חשמל; home_theater_systems_stores=קולנוע ביתי; audio_visual_equipment_store=ציוד אודיו־ויזואלי; b2b_electronic_equipment=ציוד אלקטרוני; appliance_repair_service=תיקון מוצרי חשמל; lighting_store=גופי תאורה; appliance_manufacturer
סלולר ותיקונים :: mobile_phone_store; mobile_phone_repair; phone_repair; mobile_phone_accessories; telecommunications_company=תקשורת; internet_service_provider=אינטרנט; television_service_providers=טלוויזיה
מחשבים וציוד משרדי :: computer_store; computer_hardware_company=חומרה; computers; office_supply_store=ציוד משרדי; office_equipment=ציוד משרדי; it_service_and_computer_repair=תיקון מחשבים; electronic_repair=תיקון אלקטרוניקה
רהיטים ועיצוב הבית :: furniture_store; furniture; furniture_and_home_store; home_goods_store; home_and_garden; houseware=כלי בית; mattress_store=מזרנים; mattress_manufacturing=מזרנים; carpet_store=שטיחים; kitchen_and_bath=מטבחים
פרחים ומתנות :: flowers_and_gifts_shop; flower_shop=פרחים; flower_store=פרחים; florist=פרחים; gift_shop=מתנות; gift_store=מתנות; souvenir_shop=מזכרות; party_supply=ציוד למסיבות
צעצועים ותינוקות :: toy_store; baby_store=ציוד לתינוקות; hobby_store=תחביבים; hobby_shop=תחביבים; arts_and_crafts_store=יצירה; arts_and_crafts=יצירה; video_game_store=משחקי וידאו
חומרי בניין וכלי עבודה :: hardware_store=כלי עבודה; home_improvement_store=שיפוץ הבית; building_supply_store=חומרי בניין; construction_supplies_store=חומרי בניין; lumber_store=עץ וקרשים; glass_and_mirror_sales_service=זכוכית ומראות
חיות מחמד :: pet_store; pet_supplies_store; pet_groomer=טיפוח חיות; pet_services=שירותי חיות; aquatic_pet_store=אקווריום; dog_trainer=אילוף כלבים; animal_shelter=מקלט חיות
ספורט ואופניים :: sporting_goods=ציוד ספורט; bicycle_shop=אופניים; bicycle_store=אופניים; bike_repair_maintenance=תיקון אופניים; outdoor_gear=ציוד שטח; hunting_and_fishing_supplies=ציוד דיג
מרכזי קניות וכלבו :: shopping_center=קניון; shopping_mall=קניון; mall=קניון; department_store=כלבו; outlet_store=אאוטלט; discount_store=חנות מחירים; superstore
חנויות מיוחדות :: shopping; retail; miscellaneous_store; antique_store=עתיקות; tobacco_shop=טבק; e_cigarette_store=סיגריות אלקטרוניות; smoke_shop=טבק; pop_up_shop; music_store=מוזיקה; musical_instrument_store=כלי נגינה; music_and_dvd_store=מוזיקה; board_store; wholesale_clubs; flea_market_
בתי כנסת :: synagogue; synagogues
ישיבות וכוללים :: yeshiva=ישיבה; kollel=כולל
גמ"חים וארגוני חסד :: charity_organization=ארגון חסד; charity=ארגון חסד
מוסדות דת וקהילה :: religious_organization; spiritual_center; place_of_worship; religion; q1370598; community_center=מרכז קהילתי; church_cathedral=כנסייה; church=כנסייה; catholic_church=כנסייה; baptist_church=כנסייה; mosque=מסגד; temple=מקדש; shrine=אתר קדוש; monastery=מנזר; convents_and_monasteries=מנזר
בתי עלמין והלוויות :: cemetery=בית עלמין; funeral_services_and_cemeteries=הלוויות; funeral_home=הלוויות
גני ילדים :: preschool; nursery_school; day_care_preschool=מעון יום; daycare=מעון יום; child_care_and_day_care=מעון יום; kindergarten
בתי ספר :: school; q3914; elementary_school=יסודי; middle_school=חטיבת ביניים; high_school=תיכון; private_school=פרטי; public_school=ממלכתי; religious_school=חינוך דתי; specialty_school=חינוך מיוחד; boarding_school=פנימייה
מכללות והכשרה מקצועית :: college_university=מכללה/אוניברסיטה; college_and_university=מכללה/אוניברסיטה; university=אוניברסיטה; college=מכללה; community_college=מכללה; cosmetology_school=לימודי קוסמטיקה; art_school=לימודי אמנות; cooking_school=לימודי בישול; medical_school=לימודי רפואה; vocational_school=הכשרה מקצועית; campus_building=קמפוס; student_center=קמפוס
חוגים והעשרה :: dance_school=ריקוד; dance_studio=ריקוד; music_school=מוזיקה; language_school=שפות; tutoring_center=שיעורים פרטיים; tutoring=שיעורים פרטיים; sports_and_fitness_instruction
לימוד נהיגה :: driving_school
ספריות :: library
חינוך והדרכה :: education; educational_services; educational_research_institute=מכון מחקר; career_counseling=ייעוץ קריירה
רופאים ומרפאות :: doctor; doctors_office; doctor's_office; clinic=מרפאה; medical_center=מרכז רפואי; health_and_medical; health_and_medicine; family_practice=רופא משפחה; family_medicine_doctor=רופא משפחה; pediatrician=רופא ילדים; orthopedist=אורתופד; obstetrician_and_gynecologist=נשים ויולדות; womens_health_clinic=בריאות האישה; prenatal_perinatal_care=מעקב היריון; plastic_surgeon=כירורגיה פלסטית; osteopathic_physician=אוסטיאופתיה; nurse_practitioner=אחות מוסמכת; physician; medical_service_organizations=שירותי רפואה; health_and_beauty_service_
בתי חולים :: hospital; emergency_room=מיון; q16917
בתי מרקחת :: pharmacy; drugstore
רופאי שיניים :: dentist; general_dentistry=רפואת שיניים כללית; cosmetic_dentist=שיניים אסתטיות; orthodontist=יישור שיניים; endodontist=טיפולי שורש; periodontist=חניכיים; oral_surgeon=כירורגיה אורלית; pediatric_dentist=שיניים לילדים; dental_hygienist
אופטיקה :: eyewear_and_optician; optician=אופטיקה; optometrist=אופטומטריסט; eyecare_store=אופטיקה; eye_care_clinic=מרפאת עיניים
טיפולים ופיזיותרפיה :: physical_therapy=פיזיותרפיה; physiotherapist=פיזיותרפיה; occupational_therapy=ריפוי בעיסוק; speech_therapist=קלינאות תקשורת; reflexology=רפלקסולוגיה; chiropractor=כירופרקטיקה; rehabilitation
בריאות הנפש :: psychologist=פסיכולוג; psychotherapist=פסיכותרפיה; counseling_and_mental_health=ייעוץ וטיפול נפשי; mental_health_clinic=מרפאה לבריאות הנפש; marriage_or_relationship_counselor=ייעוץ זוגי; family_counselor=ייעוץ משפחתי; abuse_and_addiction_treatment=טיפול בהתמכרויות
רפואה משלימה :: naturopathic_holistic=רפואה טבעית; acupuncture=דיקור סיני; aromatherapy=ארומתרפיה; alternative_medicine; nutritionist=תזונה; homeopath=הומאופתיה
מעבדות ובדיקות :: medical_lab=מעבדה רפואית; laboratory_testing=מעבדת בדיקות; diagnostic_services=שירותי אבחון
וטרינרים :: veterinarian; animal_hospital
ציוד רפואי :: medical_supply; surgical_appliances_and_supplies
עורכי דין :: lawyer; law_office; legal_services; divorce_and_family_law=דיני משפחה; real_estate_law=דיני מקרקעין; personal_injury_law=נזקי גוף; criminal_defense_law=משפט פלילי; bankruptcy_law=פשיטת רגל; employment_law=דיני עבודה; notary_public=נוטריון; legal
רואי חשבון וייעוץ פיננסי :: accountant=רואה חשבון; accounting=הנהלת חשבונות; financial_advising=ייעוץ פיננסי; financial_planning=תכנון פיננסי; tax_services=ייעוץ מס; investing=השקעות; mortgage_broker=יועץ משכנתאות; credit_and_debt_counseling=ייעוץ חובות; trusts=נאמנות
נדל"ן ותיווך :: real_estate; real_estate_agent=תיווך; real_estate_agency=תיווך; real_estate_service; estate_agent=תיווך; commercial_real_estate=נדל"ן מסחרי; property_management=ניהול נכסים; home_developer=יזמות; appraisal_services=שמאות; real_estate_investment=השקעות נדל"ן
ביטוח :: insurance_agency; insurance
בנקים וכספים :: bank; banks; bank_credit_union=בנק; financial_service; atms=כספומט; money_transfer_services=העברת כספים; currency_exchange=המרת מטבע; installment_loans=הלוואות
הדפסה ופרסום :: printing_services=דפוס; print_store=דפוס; sign_making=שלטים; advertising_agency=פרסום; marketing_agency=שיווק; business_advertising=פרסום; internet_marketing_service=שיווק דיגיטלי; public_relations=יחסי ציבור; media_agency=מדיה; topic_publisher=הוצאה לאור; print_media=עיתונות; screen_printing_t_shirt_printing=הדפסה על בדים
תוכנה והייטק :: software_development=פיתוח תוכנה; information_technology_company=חברת IT; it_service=שירותי IT; tech_startup=סטארט־אפ; web_designer=בניית אתרים; automation_services=אוטומציה; computer_programming
הנדסה ואדריכלות :: engineering_services=הנדסה; architectural_designer=אדריכלות; structural_engineer=הנדסת מבנים; architect=אדריכלות
עיצוב וצילום :: graphic_designer=עיצוב גרפי; interior_design=עיצוב פנים; design_studio=סטודיו לעיצוב; photography_store_and_services=צילום; photography_studio=סטודיו צילום; photography_lab=מעבדת צילום; event_photography=צילום אירועים; photographer=צילום; music_production=הפקות מוזיקה; recording_studio=אולפן הקלטות; broadcasting_media_production=הפקת מדיה; movie_television_studio=אולפן
שירותי משרד ועסקים :: professional_services; business_and_professional_services; business_service; business_to_business_services; office=משרד; business_center=מרכז עסקים; meeting_room=חדר ישיבות; conference_room=חדר ישיבות; business; company; employment_agencies=השמה; translating_and_interpreting_services=תרגום; private_investigation=חקירות; passport_and_visa_services=דרכונים וויזות; packing_supply=חומרי אריזה; business_management_services=ניהול עסקים; life_coach=אימון אישי; q783794; q4830453; b2b_science_and_technology; business_manufacturing_and_supply_; rental_service=שירותי השכרה
חשמל ותאורה :: electrician=חשמלאי; electrical_services=שירותי חשמל
אינסטלציה :: plumbing; plumber
נגרות ושיפוצים :: carpenter=נגר; carpentry=נגרות; handyman=הנדימן; painting=צבעי; countertop_installation=משטחי עבודה; furniture_assembly=הרכבת רהיטים; masonry_concrete=בנייה ובטון; patio_covers=פרגולות; home_inspector=בדק בית
קבלנים ובנייה :: contractor=קבלן; construction_services=שירותי בנייה; general_contractor=קבלן; roofing=גגות
מיזוג אוויר :: hvac_services; air_conditioning
מנעולנים ואבטחה :: key_and_locksmith=מנעולן; locksmith=מנעולן; home_security=אבטחה; fire_protection_service=הגנת אש; security_services=שירותי אבטחה; garage_door_service=דלתות חניה
ניקיון וגינון :: home_cleaning=ניקיון; janitorial_services=ניקיון; carpet_cleaning=ניקוי שטיחים; nursery_and_gardening=משתלה וגינון; landscaping=גינון; garden=גינון; pest_control_service=הדברה; pool_cleaning=ניקוי בריכות; laundry_service=כביסה; dry_cleaning=ניקוי יבש; laundromat=מכבסה; linen=מצעים וכביסה
חלונות ואלומיניום :: windows_installation=חלונות; aluminum; window_installation=חלונות
בעלי מקצוע ושירותי בית :: home_service; home_services; elevator_service=מעליות; solar_installation=אנרגיה סולארית; energy_equipment_and_solution=אנרגיה; water_supplier=אספקת מים; home_and_garden_service
מוסכים וחלפים :: automotive_repair=מוסך; automotive_repair_shop=מוסך; auto_repair=מוסך; automotive_services_and_repair=מוסך; auto_body_shop=פחחות וצבע; auto_glass_service=שמשות רכב; automotive_parts_and_accessories=חלפים ואביזרים; car_parts=חלפים ואביזרים; auto_customization=התאמות לרכב; car_window_tinting=כיסוי חלונות; car_stereo_store=מערכות שמע לרכב; truck_repair=מוסך משאיות; automotive_consultant=יעוץ רכב; automotive; auto_company; towing_service=גרירה; automotive_services
סוכנויות ורכב משומש :: car_dealer; car_dealership; automotive_dealer; used_car_dealer=רכב משומש; auto_manufacturers_and_distributors=יבואן; trailer_dealer=נגררים
תחנות דלק :: fuel; fuel_station; gas_station
שטיפת רכב וצמיגים :: car_wash=שטיפת רכב; car_wash_and_detail=שטיפה וטיפוח; auto_detailing=טיפוח רכב; tire_dealer_and_repair=צמיגים
השכרת רכב ומוניות :: car_rental_agency=השכרת רכב; car_rental=השכרת רכב; taxi_service=מוניות; taxi=מוניות; limousine_service=לימוזינות
אופנועים :: motorcycle_repair=מוסך אופנועים; motorcycle_dealer=סוכנות אופנועים
חניונים :: parking; parking_lot
תחבורה ציבורית :: bus_line; bus_stop; bus_station; train_station=תחנת רכבת; rail_station=תחנת רכבת; light_rail_station=רכבת קלה; train; public_transport
מספרות וסלוני יופי :: beauty_salon=סלון יופי; hair_salon=מספרה; barber=ספר גברים; hairdresser=מספרה; nail_salon=ציפורניים; beauty_and_spa=יופי וספא; beauty=יופי; health_and_beauty_service=שירותי יופי
קוסמטיקה וטיפוח :: cosmetic_and_beauty_supplies=חומרי קוסמטיקה; cosmetics_store=קוסמטיקה; skin_care=טיפוח עור; laser_hair_removal=הסרת שיער בלייזר; hair_removal=הסרת שיער; makeup_artist=איפור; beauty_product_supplier=ספקי יופי; hair_supply_stores=אביזרי שיער
ספא ועיסוי :: spas=ספא; spa=ספא; massage=עיסוי; massage_therapy=עיסוי
פאות :: wig_store=חנות פאות; hair_extensions=תוספות שיער
אולמות ואירועים :: event_space=אולם אירועים; convention_center=מרכז כנסים; banquet_hall=אולם אירועים; other_event; auditorium=אולם
הפקות אירועים וצילום :: event_planning=הפקת אירועים; wedding_planning=הפקת חתונות; event_service=שירותי אירועים; theatrical_productions=הפקות
פארקים וטבע :: park=פארק; botanical_garden=גן בוטני; playground=גן שעשועים; dog_park=גינת כלבים; national_park=פארק לאומי; nature_reserve=שמורת טבע; hiking_trail=שביל טיול; beach=חוף; lake=אגם; river=נחל; mountain=הר; campground=קמפינג; farm=חווה; scenic_lookout=נקודת תצפית; zoo=גן חיות; garden_; outdoor
ספורט וכושר :: gym=חדר כושר; fitness_trainer=מאמן כושר; sports_club_and_league=מועדון ספורט; pilates_studio=פילאטיס; yoga_studio=יוגה; martial_arts_club=אומנויות לחימה; boxing_class=אגרוף; gymnastics_center=התעמלות; swimming_pool=בריכה; swimming_instructor=שחייה; sports_and_recreation_venue=מתקן ספורט; sports_centre=מרכז ספורט; sports_and_fitness_instruction=אימון; tennis_court=טניס; soccer_field=מגרש כדורגל; basketball_court=מגרש כדורסל; stadium_arena=אצטדיון; stadium=אצטדיון; soccer_stadium=אצטדיון; amateur_sports_team=קבוצת ספורט; professional_sports_team=קבוצת ספורט; gym_pool=בריכה; college_gym=מתחם ספורט; rock_climbing_spot=טיפוס; boot_camp=אימון כושר; active_life; sports; sports_and_recreation; sports_club
תרבות ומוזיאונים :: museum=מוזיאון; art_museum=מוזיאון אמנות; art_gallery=גלריה; theatre=תיאטרון; theater=תיאטרון; cinema=קולנוע; movie_theater=קולנוע; concert_hall=אולם קונצרטים; performing_arts_venue=אמנויות הבמה; cultural_center=מרכז תרבות; arts_and_entertainment; landmark_and_historical_building=אתר היסטורי; castle=טירה; q24354
מלונות ואירוח :: hotel=מלון; accommodation; hostel=אכסניה; lodging; resort=אתר נופש; motel=מוטל; boarding_house=בית הארחה; holiday_rental_home=דירות נופש; vacation_rental=דירות נופש; bed_and_breakfast=צימר; guest_house=בית הארחה
נסיעות וטיולים :: travel_services; travel_company=חברת נסיעות; travel_agency=סוכנות נסיעות; travel=נסיעות; tours=טיולים; sightseeing_tour_agency=סיורים; tourist_information_and_service=מידע לתיירים; airline=חברת תעופה; airport_service=שירותי נמל תעופה; airport_terminal=נמל תעופה
בילוי ופנאי :: amusement_park=פארק שעשועים; arcade=ארקייד; bowling_alley=באולינג; escape_rooms=חדרי בריחה; escape_room=חדרי בריחה; water_park=פארק מים; attractions_and_activities=אטרקציות; attraction=אטרקציה; topic_concert_venue=אולם הופעות; festival=פסטיבל; fair=יריד; music_venue=אולם הופעות; pool_billiards=ביליארד; q570116; leisure
רשויות ומוסדות ממשלתיים :: government_building; central_government_office=משרד ממשלתי; town_hall=עירייה; city_hall=עירייה; capitol_building; government; public_service_and_government; housing_authorities; embassy_or_consulate=שגרירות/קונסוליה; embassy=שגרירות; diplomatic; armed_forces_branch=צבא; military_base=בסיס צבאי; labor_union=ארגון עובדים; political_organization=ארגון פוליטי; campaign_office=מטה בחירות; q327333
דואר ושליחויות :: post_office=דואר; shipping_center=שליחויות; courier_service=שליחויות
משטרה והצלה :: police_station=משטרה; police_department=משטרה; fire_station=כיבוי אש; fire_department=כיבוי אש; ambulance_and_ems_services=אמבולנסים
ארגונים ועמותות :: community_services_non_profits; non_governmental_association; social_service_organizations=שירותי רווחה; youth_organizations=ארגוני נוער; association; private_association; disability_services_and_support_organization=ארגוני תמיכה; non_profit; public_and_government_association; organization; agricultural_cooperatives=אגודה חקלאית; trade_union
מפעלים ותעשייה :: factory=מפעל; industrial_company; chemical_plant=מפעל כימיקלים; metal_fabricator=עבודות מתכת; metal_supplier=ספק מתכות; machine_shop=מסגריה; manufacturing; business_manufacturing_and_supply=יצרן וספק; commercial_industrial; energy_company; electric_utility_provider=חברת חשמל; pharmaceutical_companies=תרופות; b2b_textiles=טקסטיל
סיטונאות ומחסנים :: wholesale_store=סיטונאי; wholesaler=סיטונאי; storage_facility=מחסנים; warehouse=מחסן
הובלות ולוגיסטיקה :: freight_and_cargo_service=משלוחים ומטענים; moving_company=הובלות; trucking=הובלות; transportation=תחבורה; travel_and_transportation=תחבורה
ציוד תעשייתי וחקלאות :: industrial_equipment=ציוד תעשייתי; agriculture=חקלאות; agricultural_service=שירותי חקלאות; restaurant_equipment_and_supply=ציוד למסעדות
פארקים וטבע :: other_great_outdoors; cave=מערה; hot_spring=מעיין חם; fountain=מזרקה; equestrian_facility=חוות סוסים
תרבות ומוזיאונים :: historic_and_protected_site=אתר היסטורי; monument=אנדרטה; memorial_site=אתר הנצחה; artwork=יצירת אמנות
ארגונים ועמותות :: retirement_home=בית אבות; homeless_shelter=מקלט; assisted_living=דיור מוגן; political_party_office=מפלגה
נסיעות וטיולים :: airport=נמל תעופה
רשויות ומוסדות ממשלתיים :: courthouse=בית משפט; department_of_motor_vehicles=רישוי רכב
הדפסה ופרסום :: media_news_company=תקשורת; mass_media=תקשורת; radio_station=רדיו; media_news_website=אתר חדשות; social_media_agency=שיווק ברשתות
מסעדות :: diner; street_food_gathering=דוכני אוכל
בילוי ופנאי :: boat_rental_and_training=שייט; laser_tag=לייזר טאג; marina=מרינה
חנויות מיוחדות :: auction_house=בית מכירות פומביות; lottery=לוטו; stationery=נייר וכלי כתיבה; kiosk=קיוסק; art_restoration=שחזור אמנות; musical_instrument=כלי נגינה
שירותי משרד ועסקים :: occupational_safety=בטיחות בעבודה; secretarial_services=שירותי מזכירות; environmental_and_ecological_services_for_businesses=שירותי סביבה
בעלי מקצוע ושירותי בית :: fence_and_gate_sales_service=גדרות ושערים; water_treatment_equipment_and_services=מתקני מים; fireplace_service; nanny_services=שמרטפות
הובלות ולוגיסטיקה :: movers=הובלות
ניקיון וגינון :: recycling_center=מחזור
צעצועים ותינוקות :: toys=צעצועים
פרחים ומתנות :: gift=מתנות
אולמות ואירועים :: convention=כנסים
מחשבים וציוד משרדי :: computer=מחשבים; computer_coaching=הדרכת מחשבים
ציוד רפואי :: hearing_aids=מכשירי שמיעה
עורכי דין :: immigration_law=הגירה; ip_and_internet_law=קניין רוחני; contract_law=דיני חוזים
רופאים ומרפאות :: surgeon=כירורג
וטרינרים :: veterinary
מעדניות ומזון מיוחד :: deli=מעדנייה
מאפיות ולחם :: donuts=סופגניות
רפואה משלימה :: weight_loss_center=ירידה במשקל; meditation_center=מדיטציה
עיצוב וצילום :: videographer=צילום וידאו
מלונות ואירוח :: service_apartments=דירות שירות
חיות מחמד :: pet=חיות מחמד
רהיטים ועיצוב הבית :: bed=מיטות
חומרי בניין וכלי עבודה :: doityourself=עשה זאת בעצמך
מפעלים ותעשייה :: iron_and_steel_industry=ברזל ופלדה; distillery=מזקקה
חומרי בניין וכלי עבודה :: hardware=כלי עבודה; paint=צבעים; window_blind=תריסים
ממתקים ופיצוחים :: confectionery=ממתקים; nuts=פיצוחים
קוסמטיקה וטיפוח :: cosmetics=קוסמטיקה; perfumery=בשמים
מוסכים וחלפים :: car_repair=מוסך
סוכנויות ורכב משומש :: car=סוכנות רכב
ספורט ואופניים :: bicycle=אופניים
בנקים וכספים :: bureau_de_change=המרת מטבע; atm=כספומט
ניקיון וגינון :: laundry=מכבסה
בתי מרקחת :: chemist=בית מרקחת
מעדניות ומזון מיוחד :: beverages=משקאות; spices=תבלינים; nutrition_supplements=תוספי תזונה
קצביות ודגים :: seafood=דגים
ירקות ופירות :: marketplace=שוק
מכללות והכשרה מקצועית :: educational_institution=מוסד לימודים
צעצועים ותינוקות :: baby_goods=ציוד לתינוקות
ביגוד ואופנה :: tailor=תפירה ותיקונים; dressmaker=תפירה; fabric=בדים; watches_
חנויות מיוחדות :: craft=יצירה
נעליים ותיקים :: bag=תיקים
עיצוב וצילום :: photo=צילום
מיזוג אוויר :: hvac
תכשיטים ושעונים :: watches=שעונים
שירותי משרד ועסקים :: employment_agency=השמה; coworking=חללי עבודה; business_consulting=ייעוץ עסקי; telecommunication_
סלולר ותיקונים :: telecommunication=תקשורת
רהיטים ועיצוב הבית :: kitchen=מטבחים
רופאים ומרפאות :: dermatologist=רופא עור
מלונות ואירוח :: apartment=דירות נופש
פארקים וטבע :: viewpoint=נקודת תצפית
תחנות דלק :: charging_station=עמדת טעינה; gas_stations
נסיעות וטיולים :: information=מידע לתיירים; tourist_information=מידע לתיירים
ארגונים ועמותות :: ngo=עמותה
חינוך והדרכה :: research=מכון מחקר
הנדסה ואדריכלות :: land_surveying=מדידות
"""

# raw leaves that are geography / residential / noise -> dropped entirely
EXCLUDE_GEO = set("""town city county village hamlet field platform structure structure_and_geography neighbourhood suburb region state
island bay hill valley residential_building apartment_or_condo housing_development yes moving_target college_classroom
college_lab college_administrative_building college_science_building college_arts_building college_technology_building
college_engineering_building college_residence_hall college_auditorium college_cafeteria conference public_toilet pedestrian_plaza
public_plaza plaza bridge boat_or_ferry harbor_or_marina bus_stop_ platform_ surf_spot""".split())

# nightlife / adult / gambling / tattoo: not part of a directory aimed at the Haredi public (editable list)
EXCLUDE_LEAVES = set("""night_club nightclub dance_club strip_club gay_bar hookah_bar cocktail_bar wine_bar beer_bar beer_garden dive_bar
hotel_bar tapas_bar bar pub gastropub brewery karaoke casino gambling adult_entertainment sex_shop adult_store
tattoo_and_piercing tattoo_parlor tattoo lounge psychic gun_and_ammo""".split())
EXCLUDE_NAME_RE = re.compile(r'(\bpub\b|\bnight ?club\b|פאב\b|מועדון לילה|מועדון חשפנות|\bstrip ?club\b|\bsex ?shop\b)', re.I)

# ---------------------------------------------------------------------------------------------------------------
LEAF = {}
for _line in LEAF_TEXT.strip().splitlines():
    _cat, _rest = _line.split(' :: ', 1)
    _cat = _cat.strip()
    assert _cat in CATS, 'unknown category in LEAF_TEXT: ' + _cat
    for _e in _rest.split(';'):
        _e = _e.strip()
        if not _e:
            continue
        _leaf, _, _sub = _e.partition('=')
        LEAF[_leaf.strip().lower()] = (_cat, _sub.strip() or None)

# names that Overture introduced with its 2026 "taxonomy" field
OVERTURE_2026 = """
עורכי דין :: attorney_or_law_firm; legal_service
שירותי משרד ועסקים :: professional_service; corporate_or_business_office; appraisal_service; b2b_business_management_service; b2b_science_and_technology_service
ארגונים ועמותות :: social_or_community_service; youth_organization
הפקות אירועים וצילום :: party_and_event_planning; event_photography_service; event_or_party_service
רופאי שיניים :: dental_clinic; cosmetic_dentistry; orthodontics
פרחים ומתנות :: flowers_and_gifts_store
סוכנויות ורכב משומש :: auto_dealer
רפואה משלימה :: naturopathic_medicine; complementary_and_alternative_medicine; nutrition_service
רופאים ומרפאות :: health_care; outpatient_care_facility; plastic_and_reconstructive_surgery; surgery; medical_service_organization; obstetrics_and_gynecology; prenatal_and_perinatal_care; doctors_office
בריאות הנפש :: counseling; psychotherapy; psychology; family_counseling; marriage_or_relationship_counseling; behavioral_or_mental_health_clinic
אופטיקה :: eyewear_store; optometry; optician
בתי כנסת :: jewish_place_of_worship
קוסמטיקה וטיפוח :: beauty_supply_store; skin_care_and_makeup; cosmetics_and_fragrance_store; hair_supply_store
ירקות ופירות :: produce_store
ספורט ואופניים :: bike_store; sporting_goods_store; outdoor_store; sportswear_store
מוסכים וחלפים :: auto_parts_store; automotive_service; automotive_repair
קבלנים ובנייה :: building_or_construction_service
הנדסה ואדריכלות :: engineering_service
הדפסה ופרסום :: printing_service; b2b_advertising_and_marketing_service; publisher; t_shirt_printing_service; media_service
ניקיון וגינון :: janitorial_service; nursery_and_gardening_store; gardener
חומרי בניין וכלי עבודה :: hardware_home_and_garden_store
חוגים והעשרה :: tutoring_service
חינוך והדרכה :: educational_service; place_of_learning
חיות מחמד :: animal_or_pet_service
מיזוג אוויר :: hvac_service
מזון מהיר ופלאפל :: food_truck_stand
מסעדות :: casual_eatery; food_and_drink
השכרת רכב ומוניות :: car_rental_service
מעדניות ומזון מיוחד :: specialty_foods_store; vitamin_and_supplement_store
רהיטים ועיצוב הבית :: linen_store
בנקים וכספים :: money_transfer_service; bank_or_credit_union
גלידריות וקינוחים :: gelato_shop
סיטונאות ומחסנים :: food_beverage_distributor; warehouse_club_store
ביגוד ואופנה :: fashion_and_apparel_store; fashion_boutique
"""
for _line in OVERTURE_2026.strip().splitlines():
    _cat, _rest = _line.split(' :: ', 1)
    assert _cat in CATS, 'unknown category in OVERTURE_2026: ' + _cat
    for _leaf in _rest.split(';'):
        LEAF.setdefault(_leaf.strip(), (_cat, None))
EXCLUDE_GEO |= {'geographic_entities', 'military_site'}
# places of worship of other religions are not part of this directory
EXCLUDE_LEAVES |= {'christian_place_of_worship', 'muslim_place_of_worship'}

# fall-back regex rules over the full hierarchical slug (applied when no exact leaf matched)
_RX = [
    (r'restaurant|dining', 'מסעדות'), (r'pizz', 'פיצריות'), (r'bakery|pastry', 'מאפיות ולחם'), (r'cafe|coffee', 'בתי קפה'),
    (r'supermarket|grocery|convenience', 'סופרמרקטים ומכולות'), (r'clothing|apparel|fashion', 'ביגוד ואופנה'),
    (r'jewel', 'תכשיטים ושעונים'), (r'furniture', 'רהיטים ועיצוב הבית'), (r'electronic|appliance', 'חשמל ואלקטרוניקה'),
    (r'mobile_phone|cell', 'סלולר ותיקונים'), (r'synagogue', 'בתי כנסת'), (r'yeshiva', 'ישיבות וכוללים'),
    (r'church|mosque|monaster|temple|religio|spiritual', 'מוסדות דת וקהילה'), (r'kindergarten|preschool', 'גני ילדים'),
    (r'school', 'בתי ספר'), (r'universit|college', 'מכללות והכשרה מקצועית'), (r'dentist|dental', 'רופאי שיניים'),
    (r'pharmac', 'בתי מרקחת'), (r'hospital', 'בתי חולים'), (r'doctor|physician|clinic|medical|health', 'רופאים ומרפאות'),
    (r'lawyer|law_|legal', 'עורכי דין'), (r'account', 'רואי חשבון וייעוץ פיננסי'), (r'real_estate', 'נדל"ן ותיווך'),
    (r'insurance', 'ביטוח'), (r'bank|financ', 'בנקים וכספים'), (r'print|advertis|marketing', 'הדפסה ופרסום'),
    (r'software|web_|it_', 'תוכנה והייטק'), (r'automotive|car_|auto_', 'מוסכים וחלפים'), (r'beauty|hair|salon|nail', 'מספרות וסלוני יופי'),
    (r'spa$|massage', 'ספא ועיסוי'), (r'gym|fitness|sport|yoga|pilates', 'ספורט וכושר'), (r'hotel|lodg|hostel|accommodation', 'מלונות ואירוח'),
    (r'travel|tour', 'נסיעות וטיולים'), (r'museum|gallery|theat|cinema', 'תרבות ומוזיאונים'), (r'park|garden|nature|beach', 'פארקים וטבע'),
    (r'government|public_service|municipal', 'רשויות ומוסדות ממשלתיים'), (r'factory|industrial|manufactur', 'מפעלים ותעשייה'),
    (r'wholesale|warehouse|storage', 'סיטונאות ומחסנים'), (r'organization|association|non_profit|charit', 'ארגונים ועמותות'),
    (r'_law|law$|attorney', 'עורכי דין'), (r'media|radio|broadcast|news|publish', 'הדפסה ופרסום'),
    (r'outdoors|cave|spring|trail|forest|nature', 'פארקים וטבע'), (r'monument|historic|memorial|heritage|landmark', 'תרבות ומוזיאונים'),
    (r'shop|store|retail', 'חנויות מיוחדות'),
]
RULES = [(re.compile(p), c) for p, c in _RX]

# generic categories: the record's NAME is allowed to refine them
GENERIC_CATS = {'חנויות מיוחדות', 'שירותי משרד ועסקים', 'שונות', 'חינוך והדרכה', 'מוסדות דת וקהילה', 'ארגונים ועמותות',
                'בילוי ופנאי', 'גני ילדים', 'רופאים ומרפאות', 'בתי ספר', 'מפעלים ותעשייה', 'תרבות ומוזיאונים'}
EDU_SOURCES = {'edu_kindergartens', 'edu_schools'}

_NAME_RULES = [
    (r'(^|\s)(ישיבת|ישיבה|ישיבות)(\s|$|-)|^מתיבתא|^מיר\b|ישיבה (גדולה|קטנה)', 'ישיבות וכוללים', 'ישיבה'),
    (r'(^|\s)(כולל|כוללי)(\s|$|-)', 'ישיבות וכוללים', 'כולל'),
    (r'תלמוד[\s-]?תורה|(^|\s)ת"ת(\s|$)|(^|\s)חדר (ה|של|ברסלב)', 'תלמודי תורה וחדרים', 'תלמוד תורה'),
    (r'בית[\s-]?ספר|בי"ס|ביה"ס|אולפנ|סמינר|בית[\s-]?יעקב|תיכון|חטיבת ביניים|חטיבה|אורט|מקיף|ממ"ד|ממלכתי', 'בתי ספר', None),
    (r'^גן(\s|$|-)|גן ילדים|פעוטון|(^|\s)מעון(\s|$)|גנון|(^|\s)גנ"י', 'גני ילדים', None),
    (r'בית[\s-]?(ה)?כנסת|ביהכ"נ|ביה"כ|בית[\s-]?מדרש|שטיבל|קלויז|בית[\s-]?תפילה|(^|\s)מניין|(^|\s)שול(\s|$)', 'בתי כנסת', None),
    (r'מקווה|מקוה', 'מוסדות דת וקהילה', 'מקווה'),
    (r'גמ"?ח|(^|\s)חסד|צדקה|הצלה|עזר(ה)? (ל|מ)|ארגון עזר|אחים לחסד|לב ?טוב', 'גמ"חים וארגוני חסד', None),
    (r'קופת חולים|קופ"ח|שירותי בריאות כללית|מכבי שירותי בריאות|^כללית|^מאוחדת|^לאומית', 'קופות חולים', None),
    (r'(^|\s)פאות|(^|\s)פאה|סלון פאות|פיאות', 'פאות', None),
    (r'ספרי קודש|סת"?ם|ספרים|יודאיקה|תפילין|ציצית', 'ספרים וכלי קודש', None),
    (r'(^|\s)אולמי?(\s|$)|אולם אירועים|גן אירועים|(^|\s)היכל(\s|$)', 'אולמות ואירועים', None),
]
NAME_RULES = [(re.compile(p), c, s) for p, c, s in _NAME_RULES]
_QUOTES = re.compile(r"[״“”]")


def lite(name):
    """name with typographic quotes unified to ASCII quote (finals NOT folded) for the Hebrew regexes above"""
    return _QUOTES.sub('"', name or '').replace('’', "'").replace('׳', "'")


def name_rule(name, allowed=None):
    n = lite(name)
    for rx, cat, sub in NAME_RULES:
        if allowed and cat not in allowed:
            continue
        if rx.search(n):
            return cat, sub
    return None


# Upstream (Overture) files many unrelated listings under 'pharmacy' (~half of that label in the Haredi-city sample).
# A pharmacy must at least look like one; otherwise the record is re-classified from its own name (or becomes 'misc').
PHARMACY_NAME = re.compile(r'פארם|pharm|מרקחת|רוקח|דרוג|drug|ויטמין|אופטי', re.I)
_TRADE = [
    (r'עורכי דין|עורך דין|עו"ד|משרד עו', 'עורכי דין'), (r'מנעולן', 'מנעולנים ואבטחה'), (r'חשמלאי', 'חשמל ותאורה'),
    (r'אינסטלטור|אינסטלציה|שרברב', 'אינסטלציה'), (r'נגרות|נגר |שיפוצ', 'נגרות ושיפוצים'), (r'מזגנ|מיזוג', 'מיזוג אוויר'),
    (r'הובלות|מובילים', 'הובלות ולוגיסטיקה'), (r'שיניים|dent', 'רופאי שיניים'), (r'מספרה|החלקות שיער|סלון', 'מספרות וסלוני יופי'),
    (r'סטימצקי|ספרים|ספרי', 'ספרים וכלי קודש'), (r'שופרסל|סופר |מרקט|רמי לוי|יוחננוף|ויקטורי|אושר עד', 'סופרמרקטים ומכולות'),
    (r'מחשבים|מחשב', 'מחשבים וציוד משרדי'), (r'גלריה|מוזיאון', 'תרבות ומוזיאונים'), (r'רפלקסולוגיה|פיזיותרפיה|דיקור|הומאופת', 'רפואה משלימה'),
    (r'מכינה|מכללה', 'מכללות והכשרה מקצועית'), (r'רקמה|מדרסים|חדרי בריחה', 'חנויות מיוחדות'),
]
TRADE = [(re.compile(p, re.I), c) for p, c in _TRADE]


def trade_rule(name):
    n = lite(name)
    for rx, cat in TRADE:
        if rx.search(n):
            return cat, None
    return None


def leaf_of(slug):
    return (slug or '').split('_>_')[-1].strip().lower()


def classify(slug, name, source):
    """-> ('exclude', reason) | (category, sub) | (None, None)"""
    leaf = leaf_of(slug)
    full = (slug or '').lower()
    segs = [s.strip() for s in full.split('_>_') if s.strip()]
    if leaf in EXCLUDE_GEO or any(s in EXCLUDE_LEAVES for s in segs) or re.match(r'^q\d+$', leaf) and leaf not in LEAF and not name_rule(name):
        return 'exclude', 'geo/noise' if leaf in EXCLUDE_GEO or re.match(r'^q\d+$', leaf) else 'blocklist'
    if EXCLUDE_NAME_RE.search(name or ''):
        return 'exclude', 'blocklist'
    if re.match(r'^college_(classroom|lab|administrative|science|arts|technology|engineering|residence|auditorium|cafeteria)', leaf):
        return 'exclude', 'geo/noise'
    res = None
    if source in EDU_SOURCES:
        res = name_rule(name, {'ישיבות וכוללים', 'תלמודי תורה וחדרים', 'בתי ספר', 'גני ילדים', 'בתי כנסת'})
    if not res and leaf in LEAF:
        res = LEAF[leaf]
    if not res:
        for s in reversed(segs):
            if s in LEAF:
                res = LEAF[s]
                break
    if not res and full:
        for rx, cat in RULES:
            if rx.search(full):
                res = (cat, None)
                break
    if (not res or res[0] in GENERIC_CATS or not full) and name:
        nr = name_rule(name)
        if nr:
            res = nr
    if res and res[0] == 'רופאים ומרפאות' and name and re.search(r'קופת חולים|קופ"ח|כללית|מאוחדת|לאומית|מכבי', lite(name)):
        res = ('קופות חולים', res[1])
    if res and res[0] == 'בתי מרקחת' and name and not PHARMACY_NAME.search(lite(name)):
        res = name_rule(name) or trade_rule(name) or ('שונות', None)
    return res if res else (None, None)
