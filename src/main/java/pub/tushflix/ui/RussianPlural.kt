package pub.tushflix.ui

/**
 * Russian plural form for [count]: the app texts are Russian whatever the system language is,
 * so Resources plurals (which follow the system locale) do not apply.
 */
internal fun <T> russianPlural(count: Int, one: T, few: T, many: T): T {
    val tail = count % 100
    return when {
        tail in 11..14 -> many
        tail % 10 == 1 -> one
        tail % 10 in 2..4 -> few
        else -> many
    }
}
