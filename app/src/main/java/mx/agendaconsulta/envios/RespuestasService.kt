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
    private val cola = mutableListOf<Pair<String, String>>()
    // Clave del mensaje → cuándo se vio. WhatsApp vuelve a publicar la misma notificación
    // varias veces; se ignora solo si se repite en poco tiempo, para que un «Sí» de la
    // semana siguiente sí se anote.
    private val vistos = LinkedHashMap<String, Long>()
    private val VENTANA_MS = 60 * 60 * 1000L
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
        if (msgs != null && msgs.isNotEmpty()) (msgs.last() as? Bundle)?.getCharSequence("text")?.let { texto = it.toString() }
        if (titulo.equals("WhatsApp", true) || titulo.contains(":")) return
        if (Agenda.clasificar(texto) == null) return
        val clave = "$titulo|$texto"
        synchronized(cola) {
            val ahora = System.currentTimeMillis()
            vistos.entries.removeAll { ahora - it.value > VENTANA_MS }
            if (vistos.containsKey(clave)) return
            vistos[clave] = ahora
            while (vistos.size > 200) vistos.remove(vistos.keys.first())
            cola += titulo to texto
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
                    for ((titulo, texto) in lote) {
                        val c = Agenda.identificar(d, titulo)
                        val est = Agenda.clasificar(texto)
                        if (c == null || est == null) { notas += "No identifiqué a «$titulo»"; continue }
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
                notas.forEach { Util.log(this, it) }
                // Aviso inmediato: quien responde NO necesita que el psicólogo lo contacte.
                if (cambios.isNotEmpty()) Util.avisar(this,
                    if (cambios.size == 1) "Un paciente pidió cambiar su cita" else "${cambios.size} pacientes pidieron cambiar su cita",
                    cambios.joinToString("\n") + "\nComunícate para buscar otro horario.", 3)
            } catch (e: Exception) {
                Util.log(this, "No pude anotar respuestas: " + (e.message ?: e.toString()))
                synchronized(cola) { cola.addAll(0, lote) }
                h.postDelayed({ procesar() }, 5 * 60 * 1000L)
            }
        }.start()
    }
}
