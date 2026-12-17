package griffio.bookreviews.validation

class ValidationException(val errors: List<String>) : RuntimeException(errors.joinToString("; "))

class ValidationScope {
    private val errors = mutableListOf<String>()

    fun rule(condition: Boolean, message: String) {
        if (!condition) errors += message
    }

    fun finish() {
        if (errors.isNotEmpty()) throw ValidationException(errors.toList())
    }
}

fun validate(block: ValidationScope.() -> Unit) {
    ValidationScope().apply(block).finish()
}
