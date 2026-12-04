package dev.cliui.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CalcTest {
    private fun c(s: String) = Calc.format(Calc.eval(s))
    @Test fun basics() { assertEquals("14", c("2 + 3 * 4")); assertEquals("20", c("(2+3)*4")); assertEquals("1024", c("2^10")); assertEquals("-3", c("-1 - 2")); assertEquals("0.5", c("1/2")) }
    @Test fun percent() { assertEquals("450", c("18% of 2500")); assertEquals("450", c("2500 * 18%")); assertEquals("2950", c("2500 + 18%")); assertEquals("2250", c("2500 - 10%")); assertEquals("1", c("7 mod 3")) }
    @Test fun functions() { assertEquals("1.4142135624", c("sqrt(2)")); assertEquals("3", c("sqrt 9")); assertEquals("100000", c("1,00,000")) }
    @Test fun errors() { assertFailsWith<Calc.Error> { c("1/0") }; assertFailsWith<Calc.Error> { c("2 +") }; assertFailsWith<Calc.Error> { c("foo(2)") } }
}
