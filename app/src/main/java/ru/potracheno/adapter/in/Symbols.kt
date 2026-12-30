package ru.potracheno.adapter.`in`

import ru.potracheno.R
import ru.potracheno.categories.domain.IconKey

internal data class Symbol(val key: IconKey, val drawable: Int, val keywords: String) {
    val title get() = keywords.substringBefore(' ')
}

internal val groups = linkedMapOf(
    "Еда и напитки" to listOf(
        Symbol(IconKey.NUTRITION, R.drawable.symbol_nutrition, "Яблоко фрукты"),
        Symbol(IconKey.RESTAURANT, R.drawable.symbol_restaurant, "Приборы еда ресторан"),
        Symbol(IconKey.LOCAL_PIZZA, R.drawable.symbol_local_pizza, "Пицца"),
        Symbol(IconKey.CAKE, R.drawable.symbol_cake, "Торт десерт"),
        Symbol(IconKey.LUNCH_DINING, R.drawable.symbol_lunch_dining, "Бургер обед"),
        Symbol(IconKey.LOCAL_BAR, R.drawable.symbol_local_bar, "Коктейль напитки"),
        Symbol(IconKey.ICECREAM, R.drawable.symbol_icecream, "Мороженое"),
        Symbol(IconKey.BAKERY_DINING, R.drawable.symbol_bakery_dining, "Выпечка хлеб"),
        Symbol(IconKey.SET_MEAL, R.drawable.symbol_set_meal, "Рыба"),
        Symbol(IconKey.GROCERY, R.drawable.symbol_grocery, "Овощи продукты"),
        Symbol(IconKey.LOCAL_CAFE, R.drawable.symbol_local_cafe, "Чашка кофе чай кафе"),
        Symbol(IconKey.SHOPPING_BASKET, R.drawable.symbol_shopping_basket, "Корзина магазин"),
    ),
    "Транспорт" to listOf(
        Symbol(IconKey.DIRECTIONS_CAR, R.drawable.symbol_directions_car, "Автомобиль машина"),
        Symbol(IconKey.TRAIN, R.drawable.symbol_train, "Поезд электричка"),
        Symbol(IconKey.DIRECTIONS_BUS, R.drawable.symbol_directions_bus, "Автобус"),
        Symbol(IconKey.FLIGHT, R.drawable.symbol_flight, "Самолёт перелёт"),
        Symbol(IconKey.PEDAL_BIKE, R.drawable.symbol_pedal_bike, "Велосипед"),
        Symbol(IconKey.DIRECTIONS_BOAT, R.drawable.symbol_directions_boat, "Корабль"),
        Symbol(IconKey.LOCAL_TAXI, R.drawable.symbol_local_taxi, "Такси"),
        Symbol(IconKey.TRAM, R.drawable.symbol_tram, "Трамвай"),
        Symbol(IconKey.LOCAL_GAS_STATION, R.drawable.symbol_local_gas_station, "Заправка бензин топливо"),
        Symbol(IconKey.TWO_WHEELER, R.drawable.symbol_two_wheeler, "Мотоцикл"),
        Symbol(IconKey.LOCAL_SHIPPING, R.drawable.symbol_local_shipping, "Грузовик доставка"),
        Symbol(IconKey.LOCAL_PARKING, R.drawable.symbol_local_parking, "Парковка"),
    ),
    "Дом и быт" to listOf(
        Symbol(IconKey.HOME, R.drawable.symbol_home, "Дом квартира"),
        Symbol(IconKey.CHAIR, R.drawable.symbol_chair, "Диван мебель"),
        Symbol(IconKey.LIGHTBULB, R.drawable.symbol_lightbulb, "Лампочка свет"),
        Symbol(IconKey.CONSTRUCTION, R.drawable.symbol_construction, "Инструменты ремонт"),
        Symbol(IconKey.BED, R.drawable.symbol_bed, "Кровать"),
        Symbol(IconKey.SHOWER, R.drawable.symbol_shower, "Душ вода"),
        Symbol(IconKey.LOCAL_LAUNDRY_SERVICE, R.drawable.symbol_local_laundry_service, "Стирка"),
        Symbol(IconKey.CHAIR_ALT, R.drawable.symbol_chair_alt, "Стул"),
        Symbol(IconKey.KEY, R.drawable.symbol_key, "Ключ аренда"),
        Symbol(IconKey.FORMAT_PAINT, R.drawable.symbol_format_paint, "Покраска"),
        Symbol(IconKey.KITCHEN, R.drawable.symbol_kitchen, "Холодильник"),
        Symbol(IconKey.VACUUM, R.drawable.symbol_vacuum, "Пылесос уборка"),
    ),
    "Покупки" to listOf(
        Symbol(IconKey.CHECKROOM, R.drawable.symbol_checkroom, "Одежда"),
        Symbol(IconKey.SHOPPING_BAG, R.drawable.symbol_shopping_bag, "Сумка"),
        Symbol(IconKey.STEPS, R.drawable.symbol_steps, "Обувь"),
        Symbol(IconKey.WATCH, R.drawable.symbol_watch, "Часы"),
        Symbol(IconKey.REDEEM, R.drawable.symbol_redeem, "Подарок"),
        Symbol(IconKey.SHOPPING_CART, R.drawable.symbol_shopping_cart, "Тележка"),
        Symbol(IconKey.STOREFRONT, R.drawable.symbol_storefront, "Магазин"),
        Symbol(IconKey.DIAMOND, R.drawable.symbol_diamond, "Украшения"),
        Symbol(IconKey.DEVICES, R.drawable.symbol_devices, "Техника электроника"),
        Symbol(IconKey.TOYS, R.drawable.symbol_toys, "Игрушки"),
        Symbol(IconKey.BACKPACK, R.drawable.symbol_backpack, "Рюкзак"),
        Symbol(IconKey.EYEGLASSES, R.drawable.symbol_eyeglasses, "Очки"),
    ),
    "Здоровье и спорт" to listOf(
        Symbol(IconKey.ECG_HEART, R.drawable.symbol_ecg_heart, "Сердце здоровье"),
        Symbol(IconKey.MEDICAL_SERVICES, R.drawable.symbol_medical_services, "Аптечка"),
        Symbol(IconKey.MEDICATION, R.drawable.symbol_medication, "Лекарства аптека"),
        Symbol(IconKey.DENTISTRY, R.drawable.symbol_dentistry, "Зуб стоматолог"),
        Symbol(IconKey.VISIBILITY, R.drawable.symbol_visibility, "Зрение"),
        Symbol(IconKey.FITNESS_CENTER, R.drawable.symbol_fitness_center, "Гантель фитнес"),
        Symbol(IconKey.SPORTS_SOCCER, R.drawable.symbol_sports_soccer, "Футбол"),
        Symbol(IconKey.POOL, R.drawable.symbol_pool, "Бассейн"),
        Symbol(IconKey.DIRECTIONS_RUN, R.drawable.symbol_directions_run, "Бег"),
        Symbol(IconKey.SPORTS_TENNIS, R.drawable.symbol_sports_tennis, "Теннис"),
        Symbol(IconKey.SELF_IMPROVEMENT, R.drawable.symbol_self_improvement, "Йога"),
        Symbol(IconKey.MONITOR_WEIGHT, R.drawable.symbol_monitor_weight, "Весы"),
    ),
    "Развлечения и отдых" to listOf(
        Symbol(IconKey.MOVIE, R.drawable.symbol_movie, "Кино фильм"),
        Symbol(IconKey.SPORTS_ESPORTS, R.drawable.symbol_sports_esports, "Игры"),
        Symbol(IconKey.MUSIC_NOTE, R.drawable.symbol_music_note, "Музыка"),
        Symbol(IconKey.BOOK, R.drawable.symbol_book, "Книга чтение"),
        Symbol(IconKey.THEATER_COMEDY, R.drawable.symbol_theater_comedy, "Театр"),
        Symbol(IconKey.BEACH_ACCESS, R.drawable.symbol_beach_access, "Пляж отпуск"),
        Symbol(IconKey.HOTEL, R.drawable.symbol_hotel, "Отель"),
        Symbol(IconKey.PHOTO_CAMERA, R.drawable.symbol_photo_camera, "Фото"),
        Symbol(IconKey.PALETTE, R.drawable.symbol_palette, "Рисование"),
        Symbol(IconKey.CAMPING, R.drawable.symbol_camping, "Палатка туризм"),
        Symbol(IconKey.CELEBRATION, R.drawable.symbol_celebration, "Праздник"),
        Symbol(IconKey.CONFIRMATION_NUMBER, R.drawable.symbol_confirmation_number, "Билет"),
    ),
    "Финансы" to listOf(
        Symbol(IconKey.ACCOUNT_BALANCE, R.drawable.symbol_account_balance, "Банк"),
        Symbol(IconKey.PAYMENTS, R.drawable.symbol_payments, "Наличные деньги"),
        Symbol(IconKey.CREDIT_CARD, R.drawable.symbol_credit_card, "Карта кредит"),
        Symbol(IconKey.SAVINGS, R.drawable.symbol_savings, "Копилка накопления"),
        Symbol(IconKey.CURRENCY_RUBLE, R.drawable.symbol_currency_ruble, "Рубль"),
        Symbol(IconKey.RECEIPT_LONG, R.drawable.symbol_receipt_long, "Чек счета"),
        Symbol(IconKey.ACCOUNT_BALANCE_WALLET, R.drawable.symbol_account_balance_wallet, "Кошелёк"),
        Symbol(IconKey.PERCENT, R.drawable.symbol_percent, "Проценты"),
        Symbol(IconKey.CURRENCY_EXCHANGE, R.drawable.symbol_currency_exchange, "Обмен валюты"),
        Symbol(IconKey.TRENDING_UP, R.drawable.symbol_trending_up, "Инвестиции"),
        Symbol(IconKey.REQUEST_QUOTE, R.drawable.symbol_request_quote, "Налоги"),
        Symbol(IconKey.ATM, R.drawable.symbol_atm, "Банкомат"),
    ),
    "Услуги и прочее" to listOf(
        Symbol(IconKey.CALL, R.drawable.symbol_call, "Телефон связь"),
        Symbol(IconKey.WIFI, R.drawable.symbol_wifi, "Интернет"),
        Symbol(IconKey.SCHOOL, R.drawable.symbol_school, "Учёба образование"),
        Symbol(IconKey.PETS, R.drawable.symbol_pets, "Животные питомцы"),
        Symbol(IconKey.CHILD_CARE, R.drawable.symbol_child_care, "Дети"),
        Symbol(IconKey.CONTENT_CUT, R.drawable.symbol_content_cut, "Стрижка"),
        Symbol(IconKey.MAIL, R.drawable.symbol_mail, "Почта"),
        Symbol(IconKey.WORK, R.drawable.symbol_work, "Работа"),
        Symbol(IconKey.PRINT, R.drawable.symbol_print, "Печать"),
        Symbol(IconKey.SECURITY, R.drawable.symbol_security, "Страхование"),
        Symbol(IconKey.BUILD, R.drawable.symbol_build, "Сервис"),
        Symbol(IconKey.CATEGORY, R.drawable.symbol_category, "Прочее"),
    ),
)

internal val symbols = groups.values.flatten().associateBy { it.key }

internal fun searchSymbols(query: String) = groups.mapValues { (_, items) ->
    items.filter { it.keywords.contains(query.trim(), ignoreCase = true) }
}.filterValues { it.isNotEmpty() }
