package pl.mdinstal.planer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PlannerTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun job(start: String, days: Double, vararg s: Service) =
        Job(start = d(start), days = days, services = s.toSet())

    @Test fun swietaRuchome() {
        assertEquals(d("2027-03-28"), Planner.easter(2027))
        assertEquals(false, Planner.isWorkday(d("2027-03-29")))
        assertEquals(false, Planner.isWorkday(d("2027-05-27")))
        assertEquals(false, Planner.isWorkday(d("2026-12-24")))
    }

    @Test fun laczenieUslug() {
        assertEquals(1.0, Planner.duration(setOf(Service.BRAMA, Service.DOMOFON)), 0.0)
        assertEquals(1.0, Planner.duration(setOf(Service.KAMERY, Service.DOMOFON)), 0.0)
        assertEquals(2.0, Planner.duration(setOf(Service.BRAMA, Service.DOMOFON, Service.KAMERY)), 0.0)
    }

    @Test fun zlecenieOmijaWeekendISwieta() {
        val days = Planner.occupancy(job("2026-12-23", 3.0)).keys.toList()
        assertEquals(listOf(d("2026-12-23"), d("2026-12-28"), d("2026-12-29")), days)
    }

    @Test fun wolnyTerminNaWieleDni() {
        val jobs = listOf(job("2027-01-13", 1.0, Service.ALARM))
        val slot = Planner.freeSlots(jobs, setOf(Service.INSTALACJA), 5.0, d("2027-01-11")).first()
        assertEquals(d("2027-01-14"), slot.start)
        assertEquals(d("2027-01-20"), slot.end)
    }

    @Test fun proponujePolaczenie() {
        val jobs = listOf(job("2027-01-11", 1.0, Service.BRAMA))
        val slot = Planner.freeSlots(jobs, setOf(Service.DOMOFON), 1.0, d("2027-01-11")).first()
        assertEquals(jobs[0], slot.combineWith)
        val alarm = Planner.freeSlots(jobs, setOf(Service.ALARM), 1.0, d("2027-01-11")).first()
        assertNull(alarm.combineWith)
        assertEquals(d("2027-01-12"), alarm.start)
    }

    @Test fun wczesniejszeZakonczenieZwalniaDni() {
        val big = Planner.toggleDone(job("2027-01-11", 5.0, Service.INSTALACJA), Service.INSTALACJA, d("2027-01-13"))
        assertEquals(Status.ZROBIONE, big.status)
        val freed = Planner.freedDays(big)
        assertEquals(listOf(d("2027-01-14"), d("2027-01-15")), freed)
        val next = job("2027-01-20", 2.0, Service.OSPRZET)
        val tooBig = job("2027-01-21", 5.0, Service.INSTALACJA)
        assertEquals(listOf(next), Planner.pullForward(listOf(big, next, tooBig), freed, d("2027-01-13")))
    }

    @Test fun przypomnienieOMateriale() {
        val j = job("2027-01-20", 1.0, Service.BRAMA)
        assertEquals(false, Planner.needsMaterial(j, d("2027-01-12")))
        assertEquals(true, Planner.needsMaterial(j, d("2027-01-13")))
        assertEquals(false, Planner.needsMaterial(j.copy(materialsOrdered = true), d("2027-01-13")))
    }

    @Test
    fun holidayNames() {
        assertEquals("Wielkanoc", Planner.holidayName(d("2027-03-28")))
        assertEquals("Boże Ciało", Planner.holidayName(d("2027-05-27")))
        assertEquals("Zielone Świątki", Planner.holidayName(d("2027-05-16")))
        assertEquals("Wigilia", Planner.holidayName(d("2026-12-24")))
        assertEquals(null, Planner.holidayName(d("2026-12-23")))
    }

    @Test
    fun przypomnienieOMaterialeDwuetapowe() {
        val j = job("2027-01-20", 5.0, Service.INSTALACJA)
        assertNull(Planner.materialAlert(j, d("2027-01-12")))
        assertEquals(Planner.MaterialAlert.TYDZIEN, Planner.materialAlert(j, d("2027-01-13")))
        assertEquals(Planner.MaterialAlert.TYDZIEN, Planner.materialAlert(j, d("2027-01-16")))
        assertEquals(Planner.MaterialAlert.TRZY_DNI, Planner.materialAlert(j, d("2027-01-17")))
        assertEquals(Planner.MaterialAlert.TRZY_DNI, Planner.materialAlert(j, d("2027-01-20")))
        assertNull(Planner.materialAlert(j, d("2027-01-21")))
        assertNull(Planner.materialAlert(j.copy(materialsOrdered = true), d("2027-01-17")))
        assertNull(Planner.materialAlert(job("2027-01-20", 0.5, Service.OGLEDZINY), d("2027-01-17")))
    }

    @Test
    fun oglednzinyPolDnia() {
        assertEquals(0.5, Planner.duration(setOf(Service.OGLEDZINY)), 0.0)
    }
}
