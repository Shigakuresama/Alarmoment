package app.bridgealarm

/** Test-side arithmetic, derived only from the question visible on the phone. */
internal val equation = Regex("[0-9]+ [+−×÷] [0-9]+")

internal fun solveEquation(question: String): String {
    val (left, sign, right) = question.split(" ")
    val a = left.toInt()
    val b = right.toInt()
    return when (sign) {
        "+" -> a + b
        "−" -> a - b
        "×" -> a * b
        "÷" -> a / b
        else -> error("Unexpected operator")
    }.toString()
}
