package mx.agendaconsulta.envios

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** Pruebas de cuándo toca el siguiente envío automático. */
class ProgramadorTest {
    private fun cal(a: Int, mes: Int, d: Int, h: Int, m: Int) =
        Calendar.getInstance().apply { clear(); set(a, mes - 1, d, h, m) }.timeInMillis

    private fun txt(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.let {
        String.format("%04d-%02d-%02d %02d:%02d", it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1,
            it.get(Calendar.DAY_OF_MONTH), it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE))
    }

    @Test fun semanalDomingoAntesDeLaHoraEsHoy() {
        // Domingo 13 de diciembre de 2026, 10:00 am → hoy a las 7 pm.
        assertEquals("2026-12-13 19:00", txt(Programador.siguiente(Calendar.SUNDAY, "19:00", cal(2026, 12, 13, 10, 0))))
    }

    @Test fun semanalDomingoDespuesDeLaHoraEsLaSiguienteSemana() {
        assertEquals("2026-12-20 19:00", txt(Programador.siguiente(Calendar.SUNDAY, "19:00", cal(2026, 12, 13, 19, 10))))
    }

    @Test fun semanalDesdeMiercolesCaeEnDomingo() {
        assertEquals("2026-12-13 19:00", txt(Programador.siguiente(Calendar.SUNDAY, "19:00", cal(2026, 12, 9, 8, 0))))
    }

    @Test fun diarioDespuesDeLaHoraEsManana() {
        assertEquals("2026-12-11 10:00", txt(Programador.siguiente(null, "10:00", cal(2026, 12, 10, 12, 0))))
        assertEquals("2026-12-10 10:00", txt(Programador.siguiente(null, "10:00", cal(2026, 12, 10, 9, 0))))
    }

    @Test fun cruzaFinDeAnio() {
        assertEquals("2027-01-03 19:00", txt(Programador.siguiente(Calendar.SUNDAY, "19:00", cal(2026, 12, 28, 9, 0))))
    }
}
