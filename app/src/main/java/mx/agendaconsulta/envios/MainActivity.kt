package mx.agendaconsulta.envios

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.auth.api.identity.Identity
import java.util.Calendar

class MainActivity : Activity() {
    private val VERDE = Color.parseColor("#2f6f73")
    private lateinit var raiz: LinearLayout
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5)
        Programador.programar(this)
    }

    override fun onResume() { super.onResume(); pintar() }

    // ---------- piezas de la pantalla ----------
    private fun px(v: Int) = (v * dp).toInt()
    private fun texto(t: CharSequence, tam: Float = 16f, negrita: Boolean = false, color: Int = Color.parseColor("#1d2330")) =
        TextView(this).apply { text = t; textSize = tam; setTextColor(color); if (negrita) setTypeface(null, Typeface.BOLD); setPadding(0, px(3), 0, px(3)) }
    private fun boton(t: String, principal: Boolean = true, accion: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 16f
        if (principal) { setTextColor(Color.WHITE); background = GradientDrawable().apply { setColor(VERDE); cornerRadius = px(10).toFloat() } }
        setOnClickListener { accion() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) }
    }
    private fun tarjeta(titulo: String, ok: Boolean?, vararg hijos: View) {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(16), px(14), px(16), px(14))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = px(12).toFloat(); setStroke(px(1), Color.parseColor("#e3e6ec")) }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) }
        }
        val marca = when (ok) { true -> "✅ "; false -> "⚠️ "; null -> "" }
        c.addView(texto(marca + titulo, 17f, true))
        hijos.forEach { c.addView(it) }
        raiz.addView(c)
    }

    // ---------- estado de permisos ----------
    private fun leeNotificaciones() = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        ?.contains(ComponentName(this, RespuestasService::class.java).flattenToString()) == true
    private fun accesibilidad() = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.contains(ComponentName(this, EnvioService::class.java).flattenToString()) == true
    private fun bateria() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun pintar() {
        val p = Util.prefs(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#f5f6f8")) }
        raiz = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14), px(18), px(14), px(30)) }
        scroll.addView(raiz)
        raiz.addView(texto("Agenda Envíos", 24f, true, VERDE))
        raiz.addView(texto("Manda solo los recordatorios de tu Agenda de Consulta por WhatsApp y anota quién confirmó.", 15f, color = Color.parseColor("#6b7385")).apply { setPadding(0, 0, 0, px(12)) })

        val correo = p.getString("correo", "") ?: ""

        // ---------- resumen: ¿está todo listo? ----------
        val faltan = mutableListOf<String>()
        if (correo.isEmpty()) faltan += "1. Tu cuenta de Google"
        if (!leeNotificaciones()) faltan += "2. Leer las respuestas"
        if (!accesibilidad()) faltan += "3. Enviar mensajes"
        if (!bateria()) faltan += "4. Que Android no la apague"
        val sinWA = Util.paqueteWA(this) == null
        val listo = faltan.isEmpty() && !sinWA
        val resumen = when {
            sinWA -> "⚠️ No encontré WhatsApp en este teléfono. Instálalo para poder mandar recordatorios."
            listo -> "✅ Todo listo. " + Programador.descripcion(this)
            else -> "⚠️ Falta${if (faltan.size > 1) "n" else ""} ${faltan.size} paso${if (faltan.size > 1) "s" else ""} para que los recordatorios salgan solos:\n• " + faltan.joinToString("\n• ")
        }
        raiz.addView(texto(resumen, 16f, true, if (listo) VERDE else Color.parseColor("#b26a00")).apply {
            setPadding(px(14), px(12), px(14), px(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(if (listo) "#e6f2f2" else "#fff4e0")); cornerRadius = px(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) }
        })

        tarjeta("1. Tu cuenta de Google", correo.isNotEmpty(),
            texto(if (correo.isEmpty()) "Usa la misma cuenta que conectaste en el programa de tu computadora." else "Conectada: $correo", 15f),
            boton(if (correo.isEmpty()) "Conectar con Google" else "Cambiar de cuenta", correo.isEmpty()) { conectar() })

        val n = leeNotificaciones()
        tarjeta("2. Leer las respuestas", n,
            texto("Para anotar solo quién respondió SÍ o NO. En la lista, activa «Agenda Envíos».", 15f),
            boton(if (n) "Listo (ver ajuste)" else "Dar permiso", !n) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })

        val a = accesibilidad()
        val avisoRestr = if (Build.VERSION.SDK_INT >= 33 && !a)
            "\n\nSi el interruptor sale gris o dice «Ajuste restringido»: toca «Permitir ajustes restringidos» abajo, luego en la pantalla que se abre toca los 3 puntitos ⋮ (arriba a la derecha) → «Permitir ajustes restringidos», y vuelve a este paso." else ""
        val t3 = mutableListOf<View>(
            texto("Para que la app oprima «Enviar» en WhatsApp. En la lista busca «Aplicaciones instaladas» → «Agenda Envíos» y actívalo.$avisoRestr", 15f),
            boton(if (a) "Listo (ver ajuste)" else "Dar permiso", !a) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        if (avisoRestr.isNotEmpty()) t3 += boton("Permitir ajustes restringidos", false) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        tarjeta("3. Enviar mensajes", a, *t3.toTypedArray())

        val bt = bateria()
        tarjeta("4. Que Android no la apague", bt,
            texto("Para que los envíos salgan a su hora aunque no abras la app.", 15f),
            boton(if (bt) "Listo" else "Permitir", !bt) {

                try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
                catch (e: Exception) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            })

        // ---------- horario ----------
        val sem = CheckBox(this).apply {
            text = "Cada " + Agenda.DIAS[p.getInt("semDia", Calendar.SUNDAY) - 1] + " a las " + Agenda.horaTxt(p.getString("semHora", "19:00")!!) +
                ": los recordatorios de los 7 días siguientes"
            textSize = 15f; isChecked = p.getBoolean("semOn", true)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean("semOn", v).apply(); Programador.programar(this@MainActivity) }
        }
        val dia = CheckBox(this).apply {
            text = "Además, cada día a las " + Agenda.horaTxt(p.getString("diaHora", "10:00")!!) + ": los de mañana que falten (citas nuevas o movidas)"
            textSize = 15f; isChecked = p.getBoolean("diaOn", false)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean("diaOn", v).apply(); Programador.programar(this@MainActivity) }
        }
        val waBiz = Util.paqueteWA(this) == "com.whatsapp.w4b"
        tarjeta("5. ¿Cuándo los mando?", null, sem,
            boton("Cambiar día y hora del envío semanal", false) { elegirSemanal() }, dia,
            boton("Cambiar hora del envío diario", false) { elegirHora("diaHora", "10:00") },
            texto("Se envían con: " + (if (waBiz) "WhatsApp Business" else "WhatsApp"), 14f, color = Color.parseColor("#6b7385")),
            boton("Usar " + (if (waBiz) "WhatsApp normal" else "WhatsApp Business"), false) {
                p.edit().putString("wa", if (waBiz) "com.whatsapp" else "com.whatsapp.w4b").apply()
                if (Util.paqueteWA(this) == (if (waBiz) "com.whatsapp.w4b" else "com.whatsapp")) Toast.makeText(this, "No está instalado", Toast.LENGTH_LONG).show()
                pintar() },
            texto("Para cuidar tu número, los recordatorios salen uno por uno con una pausa de " +
                (Limites.PAUSA_MIN_MS / 1000) + " a " + (Limites.PAUSA_MAX_MS / 1000) + " segundos, y como máximo " +
                Limites.maxDia(this) + " al día (hoy van " + Limites.enviadosHoy(this) + ").", 14f, color = Color.parseColor("#6b7385")),
            boton("Cambiar máximo de mensajes por día", false) { elegirMaximo() },
            texto("Importante: a esa hora deja el teléfono desbloqueado (por ejemplo, cargando en tu escritorio). Si está bloqueado, te llega un aviso y se envían solos en cuanto lo desbloquees.", 14f, color = Color.parseColor("#b26a00")))

        // ---------- probar ----------
        tarjeta("Enviar ahora", null,
            texto("Revisa cuáles faltan por mandar o mándalos sin esperar al horario.", 15f),
            boton("Probar con un mensaje a mi propio número", false) { probar() },
            boton("Ver qué recordatorios faltan", false) { revisar() },
            boton("Mandar ahora los de mañana") { confirmar("manana") },
            boton("Mandar ahora los de los próximos 7 días") { confirmar("semana") })

        tarjeta("Actividad", null, texto(p.getString("log", "")!!.ifEmpty { "Todavía no hay actividad." }, 14f, color = Color.parseColor("#3b4253")))
        // Número de versión: útil cuando un psicólogo pide ayuda («¿qué versión tienes?»).
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }
        raiz.addView(texto("Agenda Envíos · versión $version", 13f, color = Color.parseColor("#9aa1b0")).apply { gravity = Gravity.CENTER })
        setContentView(scroll)
    }

    // ---------- acciones ----------
    private fun conectar() {
        Identity.getAuthorizationClient(this).authorize(Drive.solicitud())
            .addOnSuccessListener { r ->
                if (r.hasResolution()) startIntentSenderForResult(r.pendingIntent!!.intentSender, 77, null, 0, 0, 0)
                else conectado(r.accessToken)
            }
            .addOnFailureListener { e -> Toast.makeText(this, "No se pudo conectar: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        if (rc != 77) return
        try { conectado(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data).accessToken) }
        catch (e: Exception) { Toast.makeText(this, "No se conectó: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    private fun conectado(tok: String?) {
        tok ?: return
        Thread {
            val msg = try {
                val c = Drive.correo(tok)
                Util.prefs(this).edit().putString("correo", c).apply()
                val d = Drive.leer(this)
                "Conectado. Encontré tu agenda con ${Agenda.pacientes(d).size} pacientes."
            } catch (e: Exception) { e.message ?: "Error" }
            Util.log(this, msg)
            runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show(); pintar() }
        }.start()
    }

    private fun revisar() {
        Toast.makeText(this, "Revisando tu agenda…", Toast.LENGTH_SHORT).show()
        Thread {
            val txt = try {
                val d = Drive.leer(this)
                Agenda.licencia(d)?.let { throw Exception(it) }
                val (a, b) = Util.rango("semana")
                Agenda.generar(d, a, b)
                val yaEnviados = EnviadosLocal.todos(this)
                val l = Agenda.pendientes(d, a, b).filter { it.citaId !in yaEnviados }
                if (l.isEmpty()) "No falta ningún recordatorio para los próximos 7 días."
                else "Faltan ${l.size}:\n\n" + l.joinToString("\n") { "• " + Agenda.DIAS[Agenda.dowJs(it.fecha)] + " " + it.fecha.takeLast(2) + ", " + Agenda.horaTxt(it.hora) + " — " + it.nombre }
            } catch (e: Exception) { e.message ?: "Error" }
            runOnUiThread { AlertDialog.Builder(this).setTitle("Recordatorios").setMessage(txt).setPositiveButton("Cerrar", null).show() }
        }.start()
    }

    private fun probar() {
        val s = EnvioService.inst
        if (s == null) { Toast.makeText(this, "Primero activa el paso 3 «Enviar mensajes»", Toast.LENGTH_LONG).show(); return }
        val p = Util.prefs(this)
        val campo = EditText(this).apply {
            hint = "Tu número de WhatsApp (10 dígitos)"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setText(p.getString("miTel", ""))
        }
        AlertDialog.Builder(this).setTitle("Mensaje de prueba")
            .setMessage("Se mandará un mensaje solo a ti (a tu chat contigo mismo en WhatsApp). No toques el teléfono mientras se envía.")
            .setView(campo)
            .setPositiveButton("Enviar prueba") { _, _ ->
                var tel = Agenda.soloDig(campo.text.toString())
                if (tel.length == 10) tel = "52$tel"
                if (tel.length < 11) { Toast.makeText(this, "Escribe tu número completo de 10 dígitos", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                p.edit().putString("miTel", campo.text.toString()).apply()
                if (!s.prueba(tel)) Toast.makeText(this, "Hay un envío en curso; intenta en unos minutos", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun confirmar(alcance: String) {
        val s = EnvioService.inst
        if (s == null) { Toast.makeText(this, "Primero activa el paso 3 «Enviar mensajes»", Toast.LENGTH_LONG).show(); return }
        if (EnvioService.ocupado) { Toast.makeText(this, "Ya se están enviando recordatorios. Espera a que termine (te llegará un aviso).", Toast.LENGTH_LONG).show(); return }
        AlertDialog.Builder(this).setTitle("¿Mandar ahora?")
            .setMessage("Se abrirá WhatsApp y se enviarán solos los recordatorios " + (if (alcance == "manana") "de mañana" else "de los próximos 7 días") + " que todavía no se han mandado. No toques el teléfono mientras termina (puede tardar unos minutos: hay una pausa entre cada mensaje para cuidar tu número).")
            .setPositiveButton("Sí, mandar") { _, _ -> s.ronda(alcance, "manual") }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun elegirHora(clave: String, def: String, luego: (() -> Unit)? = null) {
        val (h, m) = Util.prefs(this).getString(clave, def)!!.split(":").map { it.toInt() }
        TimePickerDialog(this, { _, hh, mm ->
            Util.prefs(this).edit().putString(clave, String.format("%02d:%02d", hh, mm)).apply()
            if (hh !in Programador.HORA_INICIO until Programador.HORA_FIN)
                Toast.makeText(this, "Ojo: para no molestar a tus pacientes, los envíos automáticos solo salen de 8:00 am a 9:00 pm. A esa hora se dejarán para las 8:00 am.", Toast.LENGTH_LONG).show()
            Programador.programar(this); luego?.invoke(); pintar()
        }, h, m, false).show()
    }

    private fun elegirMaximo() {
        val opciones = intArrayOf(20, 30, 40, 50, 60)
        val textos = opciones.map { n -> "$n al día" + (if (n == Limites.MAX_DIA_DEF) " (recomendado)" else "") + (if (n > Limites.MAX_DIA_DEF) " — más riesgo" else "") }.toTypedArray()
        AlertDialog.Builder(this).setTitle("¿Cuántos mensajes al día como máximo?")
            .setItems(textos) { _, i ->
                Util.prefs(this).edit().putInt("maxDia", opciones[i]).apply()
                if (opciones[i] > Limites.MAX_DIA_DEF) Toast.makeText(this,
                    "Entre más mensajes al día, más riesgo de que WhatsApp limite tu número. Si tienes muchos pacientes, es mejor activar también el envío diario.",
                    Toast.LENGTH_LONG).show()
                pintar()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun elegirSemanal() {
        val nombres = Agenda.DIAS.map { it.replaceFirstChar { c -> c.uppercase() } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("¿Qué día?")
            .setItems(nombres) { _, i ->
                Util.prefs(this).edit().putInt("semDia", i + 1).apply()
                elegirHora("semHora", "19:00")
            }.show()
    }
}
