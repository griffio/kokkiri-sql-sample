package griffio.bookreviews.records

import java.math.BigDecimal

/** A book rating from 1.0 to 5.0 in half-point steps. */
@JvmInline
value class Rating(val value: Double) {
    init {
        require(isValid(value)) { "rating must be between 1.0 and 5.0 in half-point steps" }
    }

    fun display(): String = if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

    /** The NUMERIC(2,1) form the rating column is declared as. */
    fun toNumeric(): BigDecimal = BigDecimal.valueOf(value).setScale(1)

    companion object {
        private fun isValid(value: Double): Boolean = value in 1.0..5.0 && (value * 2.0) % 1.0 == 0.0

        fun parse(text: String?): Rating? = text?.toDoubleOrNull()?.takeIf(::isValid)?.let(::Rating)

        /** Reads the rating back out of its NUMERIC column. */
        fun of(databaseValue: BigDecimal): Rating = Rating(databaseValue.toDouble())
    }
}
