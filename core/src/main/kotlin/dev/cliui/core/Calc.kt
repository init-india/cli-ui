package dev.cliui.core

import kotlin.math.*

/**
 * calc — a pocket calculator for the command line.
 *   + - * / ^ ( )   2500 * 18%   18% of 2500   sqrt(2)   7 mod 3   pi   1e3
 * A trailing % means "percent" (x/100); 18% of 2500 = 450; 2500 + 18% = 2950 (like a shop calculator).
 */
object Calc {
    class Error(msg: String) : Exception(msg)

    fun eval(expr: String): Double = P(expr.lowercase().replace("×", "*").replace("÷", "/").replace(",", "")).run { val v = sum(); skip(); if (i < s.length) throw Error("unexpected '${s[i]}'"); v }

    fun format(v: Double): String = when {
        v.isNaN() || v.isInfinite() -> throw Error("not a number")
        v == floor(v) && abs(v) < 1e15 -> v.toLong().toString()
        else -> "%.10f".format(java.util.Locale.US, v).trimEnd('0').trimEnd('.')
    }

    private class P(val s: String) {
        var i = 0
        fun skip() { while (i < s.length && s[i] == ' ') i++ }
        fun eat(t: String): Boolean { skip(); return if (s.startsWith(t, i)) { i += t.length; true } else false }

        fun sum(): Double {
            var v = product()
            while (true) {
                if (eat("+")) v = addPct(v, true) else if (eat("-")) v = addPct(v, false) else return v
            }
        }
        // 2500 + 18% → 2500 * 1.18 ; 2500 - 10% → 2250
        private fun addPct(left: Double, plus: Boolean): Double {
            val save = i; val r = product(); skip()
            val pct = s.substring(save, i).trim().endsWith("%") && !s.substring(save, i).contains("of")
            val add = if (pct) left * r else r
            return if (plus) left + add else left - add
        }
        fun product(): Double {
            var v = power()
            while (true) {
                v = when {
                    eat("*") -> v * power()
                    eat("/") -> power().let { if (it == 0.0) throw Error("division by zero") else v / it }
                    eat("mod") -> v % power()
                    eat("of") -> v * power()
                    else -> return v
                }
            }
        }
        fun power(): Double { val b = unary(); return if (eat("^") || eat("**")) b.pow(power()) else b }
        fun unary(): Double = if (eat("-")) -unary() else if (eat("+")) unary() else postfix()
        fun postfix(): Double { var v = atom(); while (eat("%")) v /= 100; return v }
        fun atom(): Double {
            skip()
            if (eat("(")) { val v = sum(); if (!eat(")")) throw Error("missing )"); return v }
            val start = i
            if (i < s.length && (s[i].isDigit() || s[i] == '.')) {
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (i < s.length && s[i] == 'e' && i + 1 < s.length && (s[i + 1].isDigit() || s[i + 1] == '-')) { i += 2; while (i < s.length && s[i].isDigit()) i++ }
                return s.substring(start, i).toDoubleOrNull() ?: throw Error("bad number ${s.substring(start, i)}")
            }
            while (i < s.length && s[i].isLetter()) i++
            val name = s.substring(start, i)
            if (name.isEmpty()) throw Error(if (i < s.length) "unexpected '${s[i]}'" else "incomplete expression")
            when (name) { "pi" -> return PI; "e" -> return E }
            val f: (Double) -> Double = when (name) {
                "sqrt" -> ::sqrt; "abs" -> ::abs; "round" -> { x -> round(x) }; "floor" -> ::floor; "ceil" -> ::ceil
                "ln" -> ::ln; "log" -> ::log10; "sin" -> { x -> sin(Math.toRadians(x)) }; "cos" -> { x -> cos(Math.toRadians(x)) }; "tan" -> { x -> tan(Math.toRadians(x)) }
                else -> throw Error("unknown '$name'")
            }
            return f(if (eat("(")) sum().also { if (!eat(")")) throw Error("missing )") } else unary())
        }
    }
}
