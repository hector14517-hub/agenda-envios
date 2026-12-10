package mx.agendaconsulta.envios

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Util {
    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("envios", Context.MODE_PRIVATE)

    fun log(ctx: Context, t: String) {
        val p = prefs(ctx)
        val linea = SimpleDateFormat("dd/MM HH:mm", Locale.US).format(Date()) + "  " + t
        val viejo = p.getString("log", "") ?: ""
        p.edit().putString("log", (linea + "\n" + viejo).lineSequence().take(60).joinToString("\n")).apply()
    }

    fun avisar(ctx: Context, titulo: String, texto: String, id: Int = 1) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel("envios", "Recordatorios", NotificationManager.IMPORTANCE_HIGH))
        val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = android.app.Notification.Builder(ctx, "envios")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(titulo).setContentText(texto)
            .setStyle(android.app.Notification.BigTextStyle().bigText(texto))
            .setContentIntent(pi).setAutoCancel(true)
        try { nm.notify(id, b.build()) } catch (e: SecurityException) {}
    }

    /** ¿Están activos los permisos «Enviar mensajes» (accesibilidad) y «Leer las respuestas»? */
    fun permisoEnviar(ctx: Context): Boolean = android.provider.Settings.Secure.getString(ctx.contentResolver,
        android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.contains(android.content.ComponentName(ctx, EnvioService::class.java).flattenToString()) == true
    fun permisoRespuestas(ctx: Context): Boolean = android.provider.Settings.Secure.getString(ctx.contentResolver,
        "enabled_notification_listeners")
        ?.contains(android.content.ComponentName(ctx, RespuestasService::class.java).flattenToString()) == true

    fun paqueteWA(ctx: Context): String? {
        val pm = ctx.packageManager
        val pref = prefs(ctx).getString("wa", "com.whatsapp")!!
        val orden = listOf(pref, "com.whatsapp", "com.whatsapp.w4b").distinct()
        return orden.firstOrNull { try { pm.getPackageInfo(it, 0); true } catch (e: Exception) { false } }
    }

    /** Rango de fechas según el tipo de envío. */
    fun rango(alcance: String): Pair<String, String> {
        val h = Agenda.hoy()
        return when (alcance) {
            "manana" -> Agenda.addD(h, 1) to Agenda.addD(h, 1)
            else -> Agenda.addD(h, 1) to Agenda.addD(h, 7)
        }
    }
}

/** Programa las alarmas: envío semanal (un día y hora) y envío diario (citas de mañana). */
object Programador {
    /** desde: primer día de citas a recordar, cuando el envío es atrasado o pospuesto (si no, se calcula al enviar). */
    private fun pi(ctx: Context, alcance: String, rc: Int, desde: String? = null) = PendingIntent.getBroadcast(ctx, rc,
        Intent(ctx, AlarmaReceiver::class.java).putExtra("alcance", alcance).apply { if (desde != null) putExtra("desde", desde) },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Próxima vez (en milisegundos) que toca el envío: diaSemana = null para todos los días. */
    fun siguiente(diaSemana: Int?, hora: String, ahora: Long = System.currentTimeMillis()): Long {
        val (h, m) = hora.split(":").map { it.toInt() }
        val c = Calendar.getInstance().apply { timeInMillis = ahora; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        for (i in 0..8) {
            if (c.timeInMillis > ahora + 30000 && (diaSemana == null || c.get(Calendar.DAY_OF_WEEK) == diaSemana)) return c.timeInMillis
            c.add(Calendar.DAY_OF_MONTH, 1)
        }
        return c.timeInMillis
    }

    private fun poner(ctx: Context, cuando: Long, p: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, p)
        else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, p)
    }

    /**
     * Si el teléfono estaba apagado (o Android no dejó correr la alarma) a la hora del envío,
     * la hora guardada ya pasó: en vez de esperar a la siguiente semana, se manda en 2 minutos.
     * Solo se recupera si el envío perdido es reciente (máx. [ventana] ms).
     */
    private fun cuando(ctx: Context, clave: String, normal: Long, ventana: Long, retrasoMin: Int): Pair<Long, String?> {
        val p = Util.prefs(ctx)
        val previsto = p.getLong(clave, 0L)
        val ahora = System.currentTimeMillis()
        // Está por sonar (en los próximos 2 minutos): se respeta, para no pasarlo a la otra semana.
        if (previsto in ahora..(ahora + 120_000L)) return previsto to null
        if (previsto in (ahora - ventana) until ahora) {
            Util.log(ctx, "Se perdió un envío programado (teléfono apagado o en ahorro de batería); se hará en $retrasoMin minutos")
            // Se recuerdan las citas que tocaban en el envío perdido (a partir del día siguiente a cuando debió salir).
            val desde = Agenda.addD(Agenda.ymd(Calendar.getInstance().apply { timeInMillis = previsto }), 1)
            return (ahora + retrasoMin * 60_000L) to desde
        }
        p.edit().putLong(clave, normal).apply()
        return normal to null
    }

    /** Horario en que se permite mandar recordatorios automáticos (de 8:00 am a 8:59 pm). */
    const val HORA_INICIO = 8
    const val HORA_FIN = 21

    fun horaPermitida(): Boolean = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) in HORA_INICIO until HORA_FIN

    /** Deja el envío para la siguiente hora permitida (hoy o mañana a las 8:00 am). */
    fun posponer(ctx: Context, alcance: String, desde: String) {
        val c = Calendar.getInstance().apply { set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.get(Calendar.HOUR_OF_DAY) >= HORA_FIN) c.add(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, HORA_INICIO)
        poner(ctx, c.timeInMillis, pi(ctx, alcance, if (alcance == "manana") 4 else 3, desde))
    }

    fun programar(ctx: Context) {
        val p = Util.prefs(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val sem = pi(ctx, "semana", 1); val dia = pi(ctx, "manana", 2)
        am.cancel(sem); am.cancel(dia)
        programarRevision(ctx)
        if (p.getBoolean("semOn", true)) {
            val (t, desde) = cuando(ctx, "proxSem", siguiente(p.getInt("semDia", Calendar.SUNDAY), p.getString("semHora", "19:00")!!), 2 * 86_400_000L, 2)
            poner(ctx, t, if (desde == null) sem else pi(ctx, "semana", 1, desde))
        } else p.edit().remove("proxSem").apply()
        if (p.getBoolean("diaOn", false)) {
            // 4 minutos (no 2) para no chocar con un envío semanal recuperado al mismo tiempo.
            val (t, desde) = cuando(ctx, "proxDia", siguiente(null, p.getString("diaHora", "10:00")!!), 12 * 3_600_000L, 4)
            poner(ctx, t, if (desde == null) dia else pi(ctx, "manana", 2, desde))
        } else p.edit().remove("proxDia").apply()
    }

    /** Revisión diaria (9:30 am) de que los permisos sigan activos: algunas marcas los apagan solas. */
    fun programarRevision(ctx: Context) {
        val p = Util.prefs(ctx)
        val rev = pi(ctx, "revision", 5)
        ctx.getSystemService(AlarmManager::class.java).cancel(rev)
        if (p.getBoolean("semOn", true) || p.getBoolean("diaOn", false)) poner(ctx, siguiente(null, "09:30"), rev)
    }

    fun descripcion(ctx: Context): String {
        val p = Util.prefs(ctx)
        val partes = mutableListOf<String>()
        if (p.getBoolean("semOn", true)) partes += "cada " + Agenda.DIAS[p.getInt("semDia", Calendar.SUNDAY) - 1] + " a las " + Agenda.horaTxt(p.getString("semHora", "19:00")!!) + " (citas de los 7 días siguientes)"
        if (p.getBoolean("diaOn", false)) partes += "cada día a las " + Agenda.horaTxt(p.getString("diaHora", "10:00")!!) + " (citas de mañana que falten)"
        return if (partes.isEmpty()) "Envío automático apagado." else "Envío automático: " + partes.joinToString("; y ") + "."
    }
}

class AlarmaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val alcance = i.getStringExtra("alcance") ?: "semana"
        if (alcance == "revision") {
            val faltan = mutableListOf<String>()
            if (!Util.permisoEnviar(ctx)) faltan += "«Enviar mensajes»"
            if (!Util.permisoRespuestas(ctx)) faltan += "«Leer las respuestas»"
            if (faltan.isNotEmpty()) {
                Util.log(ctx, "Revisión diaria: falta el permiso " + faltan.joinToString(" y "))
                Util.avisar(ctx, "Agenda Envíos necesita tu atención",
                    "Android apagó el permiso " + faltan.joinToString(" y ") + ". Abre la app y vuelve a activarlo para que los recordatorios salgan solos.", 6)
            }
            Programador.programarRevision(ctx) // solo la revisión: no se tocan los envíos programados
            return
        }
        val desde = i.getStringExtra("desde")
        // La alarma ya sonó: se borra la hora guardada para no tomarla como «envío perdido».
        Util.prefs(ctx).edit().remove(if (alcance == "manana") "proxDia" else "proxSem").apply()
        val s = EnvioService.inst
        if (s == null) {
            Util.log(ctx, "No se envió: falta el permiso «Enviar mensajes»")
            // Se recuerda el envío pendiente: en cuanto se active el permiso, se manda solo.
            Util.prefs(ctx).edit().putString("pendientePermiso", alcance)
                .putString("pendientePermisoDesde", desde ?: Util.rango(alcance).first).apply()
            Util.avisar(ctx, "No se enviaron tus recordatorios", "Abre Agenda Envíos y activa el permiso «Enviar mensajes». En cuanto lo actives, se mandarán solos.")
        } else s.ronda(alcance, "programado", desde)
        Programador.programar(ctx)
    }
}

class ArranqueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) { Programador.programar(ctx) }
}

/**
 * Límites prudentes para reducir el riesgo de que WhatsApp bloquee el número:
 * pausa al azar entre mensajes (para no parecer un robot que manda en ráfaga),
 * un máximo de mensajes por día y un alto automático si fallan varios seguidos.
 */
object Limites {
    const val PAUSA_MIN_MS = 8_000L
    const val PAUSA_MAX_MS = 20_000L
    const val MAX_DIA_DEF = 40
    const val MAX_FALLAS_SEGUIDAS = 3

    fun pausa(): Long = PAUSA_MIN_MS + (Math.random() * (PAUSA_MAX_MS - PAUSA_MIN_MS)).toLong()

    fun maxDia(ctx: Context): Int = Util.prefs(ctx).getInt("maxDia", MAX_DIA_DEF)

    /** Cuántos se han mandado hoy (se reinicia solo al cambiar de día). */
    fun enviadosHoy(ctx: Context): Int {
        val p = Util.prefs(ctx)
        return enviados(p.getString("cuentaFecha", "") ?: "", p.getInt("cuentaN", 0), Agenda.hoy())
    }

    fun enviados(cuentaFecha: String, cuentaN: Int, hoy: String): Int = if (cuentaFecha == hoy) cuentaN else 0
    fun quedan(max: Int, enviados: Int): Int = (max - enviados).coerceAtLeast(0)

    fun quedanHoy(ctx: Context): Int = quedan(maxDia(ctx), enviadosHoy(ctx))

    fun contar(ctx: Context) {
        val n = enviadosHoy(ctx) + 1
        Util.prefs(ctx).edit().putString("cuentaFecha", Agenda.hoy()).putInt("cuentaN", n).apply()
    }
}

/**
 * Recordatorios ya enviados por WhatsApp que todavía no se pudieron anotar en la agenda
 * de Google Drive (por ejemplo, porque se fue el internet justo después de enviar).
 * Se guardan en el teléfono para no volver a mandárselos al paciente, y se anotan
 * en la agenda en cuanto haya conexión.
 */
object EnviadosLocal {
    private const val CLAVE = "enviadosSinAnotar"
    fun todos(ctx: Context): Set<String> = Util.prefs(ctx).getStringSet(CLAVE, emptySet())!!.toSet()
    @Synchronized fun agregar(ctx: Context, id: String) {
        Util.prefs(ctx).edit().putStringSet(CLAVE, todos(ctx) + id).commit()
    }
    @Synchronized fun quitar(ctx: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        Util.prefs(ctx).edit().putStringSet(CLAVE, todos(ctx) - ids.toSet()).commit()
    }
}
