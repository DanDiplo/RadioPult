package de.radiopult.app

fun initials(name: String): String {
    val words = name.trim().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> ""
        1 -> words.first().take(2)
        else -> "${words.first().first()}${words.last().first()}"
    }.uppercase().take(2)
}
