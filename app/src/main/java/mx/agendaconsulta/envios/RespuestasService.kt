package mx.agendaconsulta.envios

import android.app.Notification
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Lee las notificaciones de WhatsApp y anota en la agenda quién respondió SÍ o NO. */
class RespuestasService : NotificationListenerService() {
    private val WA = setOf("com.whatsapp", "com.whatsapp.w4b")
    private val cola = mutableListOf<Triple<String, String, String>>() // (contacto, texto, clave) por anotar
    // Mensajes ya anotados (clave → hasta cuándo recordarlo). WhatsApp vuelve a publicar la misma
    // notificación varias veces (incluso horas después); la clave lleva la hora en que el paciente
    // escribió, así un mismo «No» no se anota dos veces, pero un «Sí» de otra semana sí.
    // Se guarda en el teléfono para que sobreviva a reinicios.
    private val vistos = LinkedHashMap<String, Long>()
    private var cargados = false
    private val DIA_MS = 24 * 60 * 60 * 1000L

    private fun cargarVistos() {
        if (cargados) return
        cargados = true
        Util.prefs(this).getStringSet("respVistas", emptySet())!!.forEach { l ->
            val i = l.lastIndexOf('\t'); if (i > 0) l.substring(i + 1).toLongOrNull()?.let { vistos[l.substring(0, i)] = it }
        }
    }

    /** Agrega a lo guardado en el teléfono solo las respuestas que ya quedaron anotadas en la agenda. */
    private fun guardarVistos(claves: Collection<String>) = synchronized(cola) {
        val ahora = System.currentTimeMillis()
        val p = Util.prefs(this)
        val guardadas = p.getStringSet("respVistas", emptySet())!!.filter { l ->
            (l.substringAfterLast('\t').toLongOrNull() ?: 0L) > ahora
        }.toMutableSet()
        for (k in claves) vistos[k]?.let { guardadas += k + "\t" + it }
        p.edit().putStringSet("respVistas", guardadas).apply()
    }
    private val h = Handler(Looper.getMainLooper())

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (!WA.contains(sbn.packageName)) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return
        if (ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)) return
        val titulo = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        var texto = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        @Suppress("DEPRECATION")
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        var hora = 0L // cuándo escribió el paciente, según WhatsApp
        if (msgs != null && msgs.isNotEmpty()) (msgs.last() as? Bundle)?.let { b ->
            b.getCharSequence("text")?.let { texto = it.toString() }
            hora = b.getLong("time", 0L)
        }
        if (titulo.equals("WhatsApp", true) || titulo.contains(":")) return
        if (Agenda.clasificar(texto) == null) return
        val ahora = System.currentTimeMillis()
        // Un mensaje de hace más de 2 días que reaparece no es una respuesta nueva.
        if (hora > 0 && ahora - hora > 2 * DIA_MS) return
        val clave = if (hora > 0) "$titulo|$texto|$hora" else "$titulo|$texto"
        synchronized(cola) {
            cargarVistos()
            vistos.entries.removeAll { it.value < ahora }
            if (vistos.containsKey(clave)) return
            // Con hora del mensaje se recuerda 3 días; sin ella, solo 1 hora (para no ignorar el «Sí» de otra semana).
            vistos[clave] = ahora + if (hora > 0) 3 * DIA_MS else DIA_MS / 24
            while (vistos.size > 300) vistos.remove(vistos.keys.first())
            cola += Triple(titulo, texto, clave)
        }
        h.removeCallbacksAndMessages(null)
        h.postDelayed({ procesar() }, 4000)
    }

    private fun procesar() {
        val lote = synchronized(cola) { cola.toList().also { cola.clear() } }
        if (lote.isEmpty()) return
        Thread {
            try {
                val notas = mutableListOf<String>()
                val cambios = mutableListOf<String>() // pacientes que respondieron NO
                Drive.modificar(this) { d ->
                    var cambio = false
                    for ((titulo, texto, _) in lote) {
                        val c = Agenda.identificar(d, titulo)
                        val est = Agenda.clasificar(texto)
                        if (c == null || est == null) {
                            // Solo se anota si parece un paciente; los «sí» u «ok» de amigos o familia no se registran.
                            if (Agenda.candidatos(d, titulo).isNotEmpty()) notas += "Respuesta de «$titulo» sin un recordatorio reciente al cual anotarla"
                            continue
                        }
                        c.put("estado", est)
                        c.put("resp", texto.take(120) + " · " + Agenda.ahoraCorto())
                        c.put("u", System.currentTimeMillis())
                        cambio = true
                        val p = Agenda.pac(d, Agenda.str(c, "pid"))
                        notas += (if (est == "Confirmada") "Confirmó: " else "Pidió cambio: ") +
                            Agenda.str(p ?: c, "nombre") + " (" + Agenda.str(c, "fecha") + ")"
                        if (est == "Reagendar") {
                            val f = Agenda.str(c, "fecha")
                            cambios += Agenda.str(p ?: c, "nombre") + " (cita del " + Agenda.DIAS[Agenda.dowJs(f)] + " " +
                                f.takeLast(2).trimStart('0') + ", " + Agenda.horaTxt(Agenda.str(c, "hora")) + ")"
                        }
                    }
                    cambio
                }
                guardarVistos(lote.map { it.third }) // ya quedaron en la agenda: no volver a anotarlas aunque WhatsApp las repita
                notas.forEach { Util.log(this, it) }
                // Aviso inmediato: quien responde NO necesita que el psicólogo lo contacte.
                if (cambios.isNotEmpty()) Util.avisar(this,
                    if (cambios.size == 1) "Un paciente pidió cambiar su cita" else "${cambios.size} pacientes pidieron cambiar su cita",
                    cambios.joinToString("\n") + "\nComunícate para buscar otro horario.",
                    3000 + (System.currentTimeMillis() / 1000 % 1000).toInt()) // id distinto: un aviso no borra al anterior
            } catch (e: Exception) {
                Util.log(this, "No pude anotar respuestas: " + (e.message ?: e.toString()))
                synchronized(cola) { cola.addAll(0, lote) }
                h.postDelayed({ procesar() }, 5 * 60 * 1000L)
            }
        }.start()
    }
}
