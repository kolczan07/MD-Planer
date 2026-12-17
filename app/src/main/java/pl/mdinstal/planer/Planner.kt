package pl.mdinstal.planer

import java.time.DayOfWeek
import java.time.LocalDate

/** Cała logika terminów. Bez Androida, żeby dało się ją testować. */
object Planner {

    /** Niedziela wielkanocna (algorytm Meeusa). */
    fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        return LocalDate.of(year, (h + l - 7 * m + 114) / 31, (h + l - 7 * m + 114) % 31 + 1)
    }

    private val fixedHolidays = setOf(
        1 to 1, 1 to 6, 5 to 1, 5 to 3, 8 to 15, 11 to 1, 11 to 11, 12 to 24, 12 to 25, 12 to 26,
    )

    fun isHoliday(date: LocalDate): Boolean {
        if ((date.monthValue to date.dayOfMonth) in fixedHolidays) return true
        val easter = easter(date.year)
        // Poniedziałek Wielkanocny i Boże Ciało
        return date == easter.plusDays(1) || date == easter.plusDays(60)
    }

    fun isWorkday(date: LocalDate): Boolean =
        date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY && !isHoliday(date)

    /** Domyślny czas zlecenia: suma usług, z uwzględnieniem par robionych w jeden dzień. */
    fun duration(services: Set<Service>): Double {
        var total = services.sumOf { it.days }
        val used = mutableSetOf<Service>()
        for (pair in COMBINABLE) {
            if (services.containsAll(pair) && pair.none { it in used }) {
                total -= pair.minOf { it.days }
                used += pair
            }
        }
        return total
    }

    /**
     * Ile każdego dnia zajmuje zlecenie (1.0 = cały dzień).
     * Pierwszy dzień może być sobotą wpisaną ręcznie, kolejne to już tylko dni robocze.
     */
    fun occupancy(job: Job): Map<LocalDate, Double> {
        val start = job.start ?: return emptyMap()
        if (job.deleted) return emptyMap()
        val result = linkedMapOf<LocalDate, Double>()
        var day: LocalDate = start
        var left = job.days
        while (left > 0.0) {
            if (day == start || isWorkday(day)) {
                val part = minOf(1.0, left)
                result[day] = part
                left -= part
            }
            day = day.plusDays(1)
        }
        // Skończone wcześniej: zwalniamy dni po faktycznym zakończeniu.
        val finished = job.finishedOn ?: return result
        return result.filterKeys { !it.isAfter(finished) }
    }

    fun load(jobs: List<Job>): Map<LocalDate, Double> {
        val result = mutableMapOf<LocalDate, Double>()
        for (job in jobs) for ((day, part) in occupancy(job)) result[day] = (result[day] ?: 0.0) + part
        return result
    }

    data class Slot(val start: LocalDate, val end: LocalDate, val combineWith: Job? = null)

    /** Najbliższe wolne terminy. Ekipa się nie rozdziela, więc liczy się jeden wspólny kalendarz. */
    fun freeSlots(
        jobs: List<Job>,
        services: Set<Service>,
        days: Double,
        from: LocalDate,
        limit: Int = 6,
        horizonDays: Long = 365,
    ): List<Slot> {
        if (days <= 0.0) return emptyList()
        val load = load(jobs)
        val result = mutableListOf<Slot>()
        var day = from
        val last = from.plusDays(horizonDays)
        while (result.size < limit && !day.isAfter(last)) {
            if (isWorkday(day)) {
                val partner = combinePartner(jobs, services, days, day)
                if (partner != null) {
                    result += Slot(day, day, partner)
                } else {
                    val end = fits(load, day, days)
                    if (end != null) {
                        result += Slot(day, end)
                        // Kolejna propozycja nie nachodzi na poprzednią.
                        day = end
                    }
                }
            }
            day = day.plusDays(1)
        }
        return result
    }

    /** Zwraca ostatni dzień, jeśli od [start] jest ciągiem dość wolnego czasu. */
    private fun fits(load: Map<LocalDate, Double>, start: LocalDate, days: Double): LocalDate? {
        var day = start
        var left = days
        while (true) {
            if (isWorkday(day)) {
                val need = minOf(1.0, left)
                if (1.0 - (load[day] ?: 0.0) < need) return null
                left -= need
                if (left <= 0.0) return day
            }
            day = day.plusDays(1)
        }
    }

    /** Dzień zajęty jedną usługą, którą zwykle łączy się z nową. */
    private fun combinePartner(jobs: List<Job>, services: Set<Service>, days: Double, day: LocalDate): Job? {
        if (services.size != 1 || days > 1.0) return null
        val onDay = jobs.filter { day in occupancy(it) }
        val other = onDay.singleOrNull() ?: return null
        if (other.days > 1.0 || other.services.size != 1) return null
        return other.takeIf { setOf(services.first(), other.services.first()) in COMBINABLE }
    }

    /** Czy zlecenie nakłada się na inne (dozwolone pary w jeden dzień nie są kolizją). */
    fun conflicts(job: Job, others: List<Job>): Boolean {
        val load = load(others)
        return occupancy(job).any { (day, part) ->
            (load[day] ?: 0.0) + part > 1.0 && combinePartner(others, job.services, job.days, day) == null
        }
    }

    /** Dni robocze zwolnione przez wcześniejsze zakończenie. */
    fun freedDays(job: Job): List<LocalDate> {
        val finished = job.finishedOn ?: return emptyList()
        return occupancy(job.copy(finishedOn = null)).keys.filter { it.isAfter(finished) }
    }

    /** Zlecenia z najbliższych 2 tygodni, które zmieszczą się w zwolnionym czasie. */
    fun pullForward(jobs: List<Job>, freed: List<LocalDate>, today: LocalDate): List<Job> {
        if (freed.isEmpty()) return emptyList()
        return jobs.filter { job ->
            val start = job.start
            !job.deleted && start != null && job.status == Status.UMOWIONE &&
                start.isAfter(freed.last()) && !start.isAfter(today.plusDays(14)) &&
                job.days <= freed.size
        }.sortedBy { it.start }
    }

    /** Czy przypominać o zamówieniu materiału (tydzień przed albo później). */
    fun needsMaterial(job: Job, today: LocalDate, leadDays: Long = 7): Boolean {
        val start = job.start ?: return false
        return !job.deleted && !job.materialsOrdered && job.status == Status.UMOWIONE &&
            !start.isBefore(today) && !start.isAfter(today.plusDays(leadDays))
    }

    /** Odhaczenie usługi. Po ostatniej zlecenie jest zrobione. */
    fun toggleDone(job: Job, service: Service, today: LocalDate): Job {
        val done = if (service in job.done) job.done - service else job.done + service
        val all = job.services.isNotEmpty() && done.containsAll(job.services)
        return job.copy(
            done = done,
            status = when {
                all -> Status.ZROBIONE
                done.isNotEmpty() -> Status.W_TRAKCIE
                else -> Status.UMOWIONE
            },
            finishedOn = if (all) today else null,
        )
    }
}
