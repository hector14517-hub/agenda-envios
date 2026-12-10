package mx.agendaconsulta.envios

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Misma lógica que el programa de PC (index.html): citas fijas, mensaje y respuestas. */
object Agenda {
    val DIAS = arrayOf("domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado")
    val MESES = arrayOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
        "septiembre", "octubre", "noviembre", "diciembre")
    const val PLANTILLA_DEF = "Hola, {nombre}, te recuerdo la cita {lugar} del {dia} {num} a las {hora}. Responde SÍ para confirmar tu asistencia. Si se te presentó un imprevisto que te impida asistir, responde NO y me comunico contigo para buscar otra opción de horario, si es posible. Te recuerdo que, como acordamos en el encuadre inicial, la sesión cancelada genera el costo de honorarios acordado."

    data class Item(val citaId: String, val nombre: String, val tel: String, val texto: String, val fecha: String, val hora: String)

    // ---------- fechas ----------
    fun ymd(c: Calendar) = String.format(Locale.US, "%04d-%02d-%02d",
        c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    fun cal(s: String): Calendar {
        val p = s.split("-")
        return Calendar.getInstance().apply { clear(); set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 12, 0) }
    }
    fun hoy() = ymd(Calendar.getInstance())
    fun addD(s: String, n: Int) = ymd(cal(s).apply { add(Calendar.DAY_OF_MONTH, n) })
    fun diffDias(a: String, b: String): Long =
        Math.round((cal(b).timeInMillis - cal(a).timeInMillis) / 86400000.0)
    fun dowJs(s: String) = cal(s).get(Calendar.DAY_OF_WEEK) - 1 // 0 = domingo
    fun horaTxt(h: String): String {
        if (!h.contains(":")) return h
        val (a0, b) = h.split(":").map { it.toIntOrNull() ?: 0 }
        val am = if (a0 < 12) "am" else "pm"
        val a = if (a0 % 12 == 0) 12 else a0 % 12
        return "$a:" + String.format(Locale.US, "%02d", b) + " $am"
    }
    fun ahoraCorto(): String = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date())

    // ---------- utilidades ----------
    fun soloDig(t: String?) = (t ?: "").replace(Regex("\\D"), "")
    fun primerNombre(n: String?) = (n ?: "").trim().split(Regex("\\s+")).firstOrNull() ?: ""
    fun capital(s: String) = if (s.isEmpty()) s else s.substring(0, 1).uppercase() + s.substring(1).lowercase()
    fun str(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k, "")
    fun arr(o: JSONObject, k: String): JSONArray = o.optJSONArray(k) ?: JSONArray().also { o.put(k, it) }
    fun lista(a: JSONArray) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    fun ajustes(d: JSONObject): JSONObject = d.optJSONObject("ajustes") ?: JSONObject().also { d.put("ajustes", it) }
    fun pacientes(d: JSONObject) = lista(arr(d, "pacientes"))
    fun citas(d: JSONObject) = lista(arr(d, "citas"))
    fun pac(d: JSONObject, id: String) = pacientes(d).firstOrNull { str(it, "id") == id }
    fun activo(p: JSONObject) = if (p.has("activo")) p.optBoolean("activo", true) else true
    fun esLinea(p: JSONObject) = str(p, "modalidad") == "linea"
    fun periodo(f: String) = when (f) { "semanal" -> 7; "quincenal" -> 14; "mensual" -> 28; else -> 0 }

    fun telWA(d: JSONObject, t: String): String {
        var x = soloDig(t)
        if (x.isEmpty()) return ""
        var pais = soloDig(str(ajustes(d), "pais"))
        if (pais.isEmpty()) pais = "52"
        if (pais == "52") {
            // Formas antiguas de escribir celulares en México: 044/045 + 10 dígitos y 521 + 10.
            // (No se toca «1 + 10 dígitos»: se confunde con un número de Estados Unidos o Canadá.)
            if (x.length == 13 && (x.startsWith("044") || x.startsWith("045"))) x = x.takeLast(10)
            else if (x.length == 13 && x.startsWith("521")) x = x.takeLast(10)
        }
        if (x.length == 10) x = pais + x
        return x
    }

    // ---------- licencia (la publica el programa de PC al sincronizar) ----------
    fun licencia(d: JSONObject): String? {
        val lp = ajustes(d).optJSONObject("licPC") ?: return "Abre el programa en tu computadora y conecta Google para activar los envíos."
        val vence = str(lp, "vence")
        val est = str(lp, "estado")
        if ((est == "valida" || est == "prueba") && vence.isNotEmpty() && hoy() <= vence) return null
        return "Tu suscripción o prueba gratis terminó. Renuévala en el programa de tu computadora."
    }

    // ---------- citas fijas (igual que generarSemana en la PC, con el mismo id) ----------
    fun generar(d: JSONObject, desde: String, hasta: String): Int {
        val om = arr(d, "omitidas").let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }
        val cs = arr(d, "citas")
        var n = 0
        val ahora = System.currentTimeMillis()
        var f = desde
        while (f <= hasta) {
            for (p in pacientes(d)) {
                val per = periodo(str(p, "frecuencia"))
                val ini = str(p, "inicio"); val hora = str(p, "hora"); val pid = str(p, "id")
                if (!activo(p) || per == 0 || ini.isEmpty() || hora.isEmpty()) continue
                val dd = diffDias(ini, f)
                if (dd < 0 || dd % per != 0L) continue
                if (om.contains("$pid|$f")) continue
                if (citas(d).any { str(it, "pid") == pid && (str(it, "origen") == f || str(it, "fecha") == f) }) continue
                cs.put(JSONObject().apply {
                    put("id", "a" + pid + "_" + f.replace("-", "")); put("pid", pid); put("fecha", f); put("hora", hora)
                    put("origen", f); put("auto", true); put("estado", "Pendiente"); put("enviado", JSONObject.NULL)
                    put("resp", ""); put("notas", ""); put("u", ahora)
                })
                n++
            }
            f = addD(f, 1)
        }
        return n
    }

    fun mensaje(d: JSONObject, c: JSONObject, p: JSONObject): String {
        val a = ajustes(d)
        var nombre = str(p, "saludo").ifBlank { capital(primerNombre(str(p, "nombre"))) }
        nombre = nombre.replace(Regex("^\\s*(hola|buen[oa]s?\\s+\\w+)[\\s,]*", RegexOption.IGNORE_CASE), "").trim()
            .ifEmpty { capital(primerNombre(str(p, "nombre"))) }
        val f = str(c, "fecha"); val k = cal(f)
        val vars = mapOf(
            "nombre" to nombre, "dia" to DIAS[dowJs(f)], "num" to k.get(Calendar.DAY_OF_MONTH).toString(),
            "mes" to MESES[k.get(Calendar.MONTH)],
            "fecha" to DIAS[dowJs(f)] + " " + k.get(Calendar.DAY_OF_MONTH) + " de " + MESES[k.get(Calendar.MONTH)],
            "hora" to horaTxt(str(c, "hora")),
            "lugar" to if (esLinea(p)) "en línea" else "en consultorio",
            "sede" to if (esLinea(p)) "en línea" else str(p, "sede"),
            "profesional" to str(a, "profesional"))
        val plantilla = str(a, "plantilla").ifBlank { PLANTILLA_DEF }
        return Regex("\\{(\\w+)\\}").replace(plantilla) { m -> vars[m.groupValues[1]] ?: m.value }
    }

    /** Recordatorios por mandar entre dos fechas (incluidas). */
    fun pendientes(d: JSONObject, desde: String, hasta: String): List<Item> =
        citas(d).filter { c ->
            val f = str(c, "fecha")
            f in desde..hasta && str(c, "estado") == "Pendiente" && str(c, "enviado").isEmpty()
        }.mapNotNull { c ->
            val p = pac(d, str(c, "pid")) ?: return@mapNotNull null
            val tel = telWA(d, str(p, "tel1"))
            if (!activo(p) || tel.isEmpty()) null
            else Item(str(c, "id"), str(p, "nombre"), tel, mensaje(d, c, p), str(c, "fecha"), str(c, "hora"))
        }.sortedBy { it.fecha + it.hora }

    /**
     * Días de citas que cubre un envío: (desde, hasta), ambos incluidos.
     * base = primer día original (mañana, o el día que le tocaba a un envío atrasado/pospuesto).
     * El fin se calcula con la base original y el inicio nunca es antes de hoy.
     */
    fun rangoEnvio(alcance: String, base: String, hoy: String): Pair<String, String> {
        val hasta = addD(base, if (alcance == "manana") 0 else 6)
        return (if (base < hoy) hoy else base) to hasta
    }

    fun minutos(h: String): Int {
        val p = h.split(":")
        return (p.getOrNull(0)?.trim()?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.trim()?.toIntOrNull() ?: 0)
    }

    /** Quita las citas de hoy cuya hora ya pasó (ya no tiene caso recordarlas). */
    fun quitarPasadas(l: List<Item>, hoy: String, minAhora: Int): List<Item> =
        l.filter { it.fecha > hoy || (it.fecha == hoy && minutos(it.hora) > minAhora) }

    fun marcarEnviadas(d: JSONObject, ids: Collection<String>) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        val ahora = System.currentTimeMillis()
        for (c in citas(d)) if (str(c, "id") in ids) { c.put("enviado", iso); c.put("u", ahora) }
    }

    // ---------- respuestas ----------
    private val FIN = "(?=[\\s,.!?:;)]|$)"
    // Saludo o agradecimiento opcional al inicio: «Buenas tardes, sí», «Gracias, ahí estaré».
    private val SAL = "(?:(?:hola|buen[oa]?s?(?:\\s+(?:d[ií]as?|tardes|noches))?|(?:muchas\\s+)?gracias)[\\s,.!¡]*)*"
    private val SI = Regex("^\\s*$SAL[¡!]?\\s*((s[ií]+|claro|confirm\\w*|ok(ay)?|va(?=[\\s,.!]*(gracias|ah[ií] estar[ée]|nos vemos)?[\\s,.!]*(👍|✅)?[\\s.!]*$)|de acuerdo|perfecto|ah[ií] (estar[ée]|nos vemos))$FIN|👍|✅)", RegexOption.IGNORE_CASE)
    private val NO = Regex("^\\s*$SAL[¡!]?\\s*no+p?$FIN(?!\\s+(s[eé]|hay problema|te preocupes))", RegexOption.IGNORE_CASE)
    fun clasificar(t: String): String? = when {
        SI.containsMatchIn(t) -> "Confirmada"
        NO.containsMatchIn(t) -> "Reagendar"
        else -> null
    }

    private val QUITAR = setOf("px", "ejemplo", "sr", "sra", "dr", "dra", "lic", "psic")
    fun tokens(s: String): List<String> {
        val t = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .replace(Regex("[^a-z0-9 ]"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val i = t.indexOf("px")
        return (if (i >= 0) t.subList(0, i) else t).filter { it !in QUITAR }
    }

    /** Busca la cita a la que responde quien escribe (por nombre del contacto o por número). */
    /** Ids de los pacientes que podrían ser quien escribe (por nombre del contacto o por número). */
    fun candidatos(d: JSONObject, titulo: String): Set<String> {
        val limpio = titulo.replace(Regex("\\s*\\(\\d+ mensajes?\\)\\s*$", RegexOption.IGNORE_CASE), "")
        val dig = soloDig(limpio)
        val tt = tokens(limpio)
        return pacientes(d).filter { p ->
            if (dig.length >= 10) soloDig(str(p, "tel1")).takeLast(10) == dig.takeLast(10) ||
                soloDig(str(p, "tel2")).takeLast(10) == dig.takeLast(10)
            else tt.isNotEmpty() && tokens(str(p, "nombre")).let { pn -> tt.all { it in pn } }
        }.map { str(it, "id") }.toSet()
    }

    fun identificar(d: JSONObject, titulo: String): JSONObject? {
        val cand = candidatos(d, titulo)
        if (cand.isEmpty()) return null
        val hoy = hoy()
        val cs = citas(d).filter { c ->
            str(c, "pid") in cand && str(c, "enviado").isNotEmpty() && str(c, "fecha") >= addD(hoy, -1) &&
                str(c, "fecha") <= addD(hoy, 9) && str(c, "estado") in setOf("Pendiente", "Reagendar", "Confirmada")
        }.sortedBy { str(it, "fecha") + str(it, "hora") }
        if (cs.isEmpty()) return null
        if (cs.map { str(it, "pid") }.toSet().size > 1) return null // dos pacientes con el mismo nombre: no adivinar
        return cs.first()
    }
}
