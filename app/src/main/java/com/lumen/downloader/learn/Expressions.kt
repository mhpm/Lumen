package com.lumen.downloader.learn

/** Una expresión de varias palabras ("get rid of") con su significado real en español. */
data class Expression(
    /** Forma base, en minúsculas: "get rid of" */
    val phrase: String,
    val meaning: String,
    /** Phrasal verb (verbo + partícula) o expresión fija */
    val isPhrasalVerb: Boolean,
) {
    val tokens: List<String> = phrase.split(' ')
    val kindLabel: String get() = if (isPhrasalVerb) "Phrasal verb" else "Expresión"
}

/** Dónde aparece una expresión dentro de una frase: palabras [start]..[end] (incluidas). */
data class ExpressionMatch(val start: Int, val end: Int, val expression: Expression, val text: String)

/**
 * Detecta phrasal verbs y expresiones comunes en una frase. Reconoce los verbos conjugados
 * ("got rid of", "picked up") y los phrasal verbs separados por un pronombre ("turn it off").
 * El diccionario está escrito a mano: estas expresiones casi nunca se traducen bien palabra por palabra.
 */
object Expressions {

    // v = phrasal verb, e = expresión. Formato: tipo|frase|significado
    private val RAW = """
v|get rid of|deshacerse de; librarse de
v|get up|levantarse
v|get out|salir; irse
v|get in|entrar; subir (a un auto)
v|get on|subir (a un bus o tren); llevarse bien
v|get off|bajar (de un transporte)
v|get over|superar (algo malo)
v|get along|llevarse bien
v|get along with|llevarse bien con
v|get back|volver; recuperar
v|get away|escaparse
v|get away with|salirse con la suya
v|get by|arreglárselas
v|get through|superar; terminar; lograr comunicarse
v|get into|meterse en; aficionarse a
v|get used to|acostumbrarse a
v|get ready|prepararse
v|get lost|perderse
v|get better|mejorar
v|get worse|empeorar
v|get together|reunirse
v|get in touch|ponerse en contacto
v|give up|rendirse; dejar (un hábito)
v|give back|devolver
v|give away|regalar; revelar (un secreto)
v|give in|ceder
v|go on|continuar; pasar (¿qué pasa?)
v|go out|salir (de fiesta, en una cita)
v|go back|volver
v|go away|irse
v|go ahead|adelante; seguir
v|go over|repasar; revisar
v|go through|pasar por (algo difícil); revisar
v|go up|subir
v|go down|bajar
v|go off|sonar (una alarma); explotar; echarse a perder
v|go with|combinar con; elegir
e|going to|ir a (futuro o a un lugar)
v|look for|buscar
v|look after|cuidar
v|look at|mirar
v|look forward to|tener ganas de; esperar con ilusión
v|look up|buscar (información)
v|look out|¡cuidado!
v|look into|investigar
v|look like|parecerse a; parece que
v|look up to|admirar
v|come on|¡vamos!; ¡anda!
v|come back|volver
v|come in|entrar; pasar
v|come up|surgir
v|come up with|ocurrírsele (una idea); inventar
v|come across|encontrarse con; dar la impresión de
v|come out|salir; publicarse
v|come over|venir (a casa)
v|come from|venir de; ser de
v|come down|bajar
v|take off|despegar; quitarse (ropa)
v|take on|asumir (un reto o trabajo)
v|take out|sacar
v|take over|tomar el control
v|take care of|cuidar de; encargarse de
v|take part in|participar en
v|take place|tener lugar; ocurrir
v|take after|parecerse a (un familiar)
v|take up|empezar (un pasatiempo); ocupar (espacio)
v|take back|retirar (lo dicho); devolver
e|take it easy|tomárselo con calma
e|take a look|echar un vistazo
v|make up|inventar; maquillarse; reconciliarse
v|make up for|compensar
e|make sure|asegurarse
e|make sense|tener sentido
v|make out|distinguir; entender; besarse
e|make fun of|burlarse de
e|make a decision|tomar una decisión
e|make a mistake|cometer un error
e|make friends|hacer amigos
v|put on|ponerse (ropa); subir de peso
v|put off|posponer
v|put up with|aguantar; soportar
v|put away|guardar
v|put out|apagar (un fuego)
v|put down|dejar; menospreciar
v|turn on|encender
v|turn off|apagar
v|turn up|subir (el volumen); aparecer
v|turn down|bajar (el volumen); rechazar
v|turn out|resultar
v|turn into|convertirse en
v|turn around|darse la vuelta
v|find out|averiguar; descubrir
v|find out about|enterarse de
v|figure out|entender; resolver
v|work out|hacer ejercicio; resolver; salir bien
v|point out|señalar
v|pick up|recoger; levantar; aprender rápido
v|pick out|elegir
v|set up|montar; organizar; configurar
v|set off|salir de viaje; activar
v|run out of|quedarse sin
v|run out|agotarse
v|run into|toparse con
v|run away|huir
v|break down|averiarse; derrumbarse (emocionalmente)
v|break up|terminar (una relación)
v|break into|entrar a robar
v|bring up|mencionar; criar
v|bring back|traer de vuelta
v|call off|cancelar
v|call back|devolver la llamada
v|carry on|continuar
v|check out|echar un vistazo; dejar el hotel
v|check in|registrarse
v|cheer up|animar(se)
v|calm down|calmarse
v|clean up|limpiar; ordenar
v|deal with|lidiar con; encargarse de
v|end up|terminar (en algo); acabar
v|fill in|rellenar (un formulario); sustituir
v|fill out|rellenar (un formulario)
v|fall apart|desmoronarse
v|fall down|caerse
e|fall in love|enamorarse
e|fall asleep|quedarse dormido
v|grow up|crecer; madurar
v|hang out|pasar el rato
v|hang on|espera; aguanta
v|hang up|colgar (el teléfono)
v|hold on|espera un momento; agárrate
v|keep on|seguir (haciendo algo)
v|keep up|mantener el ritmo
v|keep up with|seguir el ritmo de
e|keep in touch|mantenerse en contacto
v|let down|decepcionar
v|log in|iniciar sesión
v|show up|aparecer; presentarse
v|show off|presumir
v|shut up|callarse
v|sit down|sentarse
v|stand up|ponerse de pie
v|stand out|destacar
v|stand for|significar; representar
v|throw away|tirar (a la basura)
v|try on|probarse (ropa)
v|try out|probar
v|wake up|despertarse
v|warm up|calentar; entrar en calor
v|watch out|¡cuidado!; tener cuidado
v|wait for|esperar a
v|think about|pensar en
v|think of|pensar en; ocurrírsele
v|care about|importarle (algo a alguien)
v|depend on|depender de
v|belong to|pertenecer a
v|listen to|escuchar
v|rely on|contar con; confiar en
v|sort out|resolver; ordenar
e|pay attention|prestar atención
v|pay back|devolver (dinero)
e|used to|solía; acostumbraba
e|be used to|estar acostumbrado a
e|have to|tener que
e|had better|más vale que
e|would rather|preferiría
e|a lot of|mucho; muchos
e|lots of|muchos; mucho
e|kind of|algo así; más o menos
e|sort of|más o menos; algo así
e|a bit|un poco
e|a little bit|un poquito
e|as well|también
e|as well as|además de
e|at least|al menos
e|at all|para nada; en absoluto
e|at first|al principio
e|at last|por fin
e|at the moment|en este momento
e|at the end of the day|al fin y al cabo
e|by the way|por cierto
e|in fact|de hecho
e|in order to|para; con el fin de
e|in front of|delante de
e|in charge of|a cargo de
e|instead of|en lugar de
e|of course|por supuesto; claro
e|on purpose|a propósito
e|on the other hand|por otro lado
e|on time|a tiempo; puntual
e|in time|a tiempo (con margen)
e|right now|ahora mismo
e|right away|enseguida
e|so far|hasta ahora
e|as soon as|en cuanto; tan pronto como
e|as long as|siempre que; mientras
e|even though|aunque
e|even if|aunque; incluso si
e|no matter|no importa
e|more or less|más o menos
e|for good|para siempre
e|for sure|seguro; sin duda
e|all of a sudden|de repente
e|in the end|al final
e|first of all|antes que nada
e|each other|el uno al otro; mutuamente
e|no way|¡ni hablar!; ¡no puede ser!
e|you know|¿sabes?; o sea (muletilla)
e|i mean|o sea; quiero decir (muletilla)
e|by heart|de memoria
e|have a look|echar un vistazo
e|have fun|divertirse
e|up to you|tú decides; depende de ti
e|a piece of cake|pan comido; muy fácil
e|break the ice|romper el hielo
e|hit the road|ponerse en camino
e|call it a day|dar por terminado el día
e|under the weather|algo enfermo; indispuesto
e|cost an arm and a leg|costar un ojo de la cara
e|once in a while|de vez en cuando
e|from time to time|de vez en cuando
e|on the way|de camino
e|by myself|yo solo; por mí mismo
e|on my own|por mi cuenta; solo
e|the thing is|lo que pasa es que
e|what's up|¿qué tal?; ¿qué pasa?
e|how come|¿cómo es que…?; ¿por qué?
e|i guess|supongo
e|it depends|depende
e|a couple of|un par de; unos cuantos
e|such as|como (por ejemplo)
e|according to|según
e|because of|por; debido a
e|thanks to|gracias a
e|due to|debido a
e|rather than|en lugar de
e|let's say|digamos
e|to be honest|para ser sincero
""".trimIndent()

    val all: List<Expression> = RAW.lines().filter { it.isNotBlank() }.map { line ->
        val (kind, phrase, meaning) = line.split('|')
        Expression(phrase.trim(), meaning.trim(), isPhrasalVerb = kind == "v")
    }

    /** Partículas de los phrasal verbs: entre el verbo y ellas puede ir un pronombre ("turn it off"). */
    private val PARTICLES = setOf("up", "down", "off", "on", "out", "in", "away", "back", "over", "around", "through")
    private val OBJECTS = setOf("it", "them", "him", "her", "me", "us", "you", "this", "that", "these", "those", "everything", "something")

    private val IRREGULAR = mapOf(
        "be" to listOf("am", "is", "are", "was", "were", "been", "being", "i'm", "you're", "we're", "they're", "he's", "she's", "it's"),
        "have" to listOf("has", "had", "having"),
        "get" to listOf("gets", "got", "gotten", "getting"),
        "go" to listOf("goes", "went", "gone", "going"),
        "come" to listOf("comes", "came", "coming"),
        "take" to listOf("takes", "took", "taken", "taking"),
        "give" to listOf("gives", "gave", "given", "giving"),
        "make" to listOf("makes", "made", "making"),
        "put" to listOf("puts", "putting"),
        "run" to listOf("runs", "ran", "running"),
        "break" to listOf("breaks", "broke", "broken", "breaking"),
        "bring" to listOf("brings", "brought", "bringing"),
        "find" to listOf("finds", "found", "finding"),
        "fall" to listOf("falls", "fell", "fallen", "falling"),
        "hold" to listOf("holds", "held", "holding"),
        "keep" to listOf("keeps", "kept", "keeping"),
        "let" to listOf("lets", "letting"),
        "set" to listOf("sets", "setting"),
        "show" to listOf("shows", "showed", "shown", "showing"),
        "stand" to listOf("stands", "stood", "standing"),
        "throw" to listOf("throws", "threw", "thrown", "throwing"),
        "wake" to listOf("wakes", "woke", "woken", "waking"),
        "grow" to listOf("grows", "grew", "grown", "growing"),
        "hang" to listOf("hangs", "hung", "hanging"),
        "sit" to listOf("sits", "sat", "sitting"),
        "think" to listOf("thinks", "thought", "thinking"),
        "pay" to listOf("pays", "paid", "paying"),
        "deal" to listOf("deals", "dealt", "dealing"),
        "cost" to listOf("costs", "costing"),
        "hit" to listOf("hits", "hitting"),
        "shut" to listOf("shuts", "shutting"),
        "let's" to listOf("lets"),
    )

    /** Formas posibles de un verbo: look → looks, looked, looking; stop → stopped… */
    private fun forms(base: String): Set<String> {
        IRREGULAR[base]?.let { return (it + base).toSet() }
        val out = mutableSetOf(base, base + "s", base + "es", base + "ed", base + "d", base + "ing")
        if (base.endsWith("e")) out += base.dropLast(1) + "ing"
        if (base.endsWith("y") && base.length > 2 && base[base.length - 2] !in "aeiou") {
            out += base.dropLast(1) + "ies"
            out += base.dropLast(1) + "ied"
        }
        // Consonante final doble en verbos cortos: stop → stopped, plan → planning
        if (base.length in 3..4 && base.last() !in "aeiouwxy" && base[base.length - 2] in "aeiou" && base[base.length - 3] !in "aeiou") {
            out += base + base.last() + "ed"
            out += base + base.last() + "ing"
        }
        return out
    }

    /** Primer token → expresiones que empiezan con alguna de sus formas. */
    private val byFirstForm: Map<String, List<Expression>> = buildMap<String, MutableList<Expression>> {
        all.forEach { e ->
            val first = e.tokens.first()
            // Solo se conjuga si empieza con un verbo ("a lot of" no tiene formas)
            val keys = if (e.isPhrasalVerb || first in IRREGULAR) forms(first) else setOf(first)
            keys.forEach { f -> getOrPut(f) { mutableListOf() }.add(e) }
        }
    }

    fun normalize(word: String): String =
        word.lowercase().replace('’', '\'').trim { !it.isLetterOrDigit() && it != '\'' }

    /** Expresiones de la frase, sin superponerse (gana la más larga). */
    fun find(words: List<String>): List<ExpressionMatch> {
        val norm = words.map(::normalize)
        val found = mutableListOf<ExpressionMatch>()
        var i = 0
        while (i < norm.size) {
            val best = byFirstForm[norm[i]].orEmpty()
                .mapNotNull { e -> matchAt(norm, i, e)?.let { end -> end to e } }
                .maxByOrNull { (end, e) -> (end - i) * 100 + e.tokens.size }
            if (best != null) {
                val (end, e) = best
                found += ExpressionMatch(i, end, e, words.subList(i, end + 1).joinToString(" ") { it.trim { c -> !c.isLetterOrDigit() && c != '\'' && c != '’' } })
                i = end + 1
            } else {
                i++
            }
        }
        return found
    }

    /** Índice de la última palabra si [e] empieza en [start]; null si no coincide. */
    private fun matchAt(norm: List<String>, start: Int, e: Expression): Int? {
        var pos = start + 1
        for (t in 1 until e.tokens.size) {
            val token = e.tokens[t]
            if (pos < norm.size && norm[pos] == token) {
                pos++
                continue
            }
            // "turn it off": un pronombre entre el verbo y la partícula
            val separable = e.isPhrasalVerb && t == 1 && e.tokens.size == 2 && token in PARTICLES
            if (separable && pos + 1 < norm.size && norm[pos] in OBJECTS && norm[pos + 1] == token) {
                pos += 2
                continue
            }
            return null
        }
        return pos - 1
    }
}
