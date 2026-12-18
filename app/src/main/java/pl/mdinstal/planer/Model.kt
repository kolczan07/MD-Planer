package pl.mdinstal.planer

import java.time.LocalDate
import java.util.UUID

/** Typ usługi. [days] to domyślny czas w dniach roboczych (z zapasem), [people] ile osób jedzie. */
enum class Service(val label: String, val days: Double, val people: Int) {
    INSTALACJA("Instalacja domowa", 5.0, 3),
    OSPRZET("Montaż osprzętu", 2.0, 2),
    BRAMA("Brama", 1.0, 2),
    DOMOFON("Domofon", 1.0, 2),
    ALARM("System alarmowy", 1.0, 2),
    KAMERY("Kamery", 1.0, 2),
    POMPA("Pompa ciepła", 1.0, 2),
    OGLEDZINY("Oględziny", 0.5, 2),
    INNE("Inne prace", 1.0, 2),
}

/** Pary, które zwykle mieszczą się razem w jeden dzień. */
val COMBINABLE: List<Set<Service>> = listOf(
    setOf(Service.BRAMA, Service.DOMOFON),
    setOf(Service.KAMERY, Service.DOMOFON),
)

/** Pomocnik z doskoku, o którego apka pyta przy danej usłudze. */
enum class Helper(val label: String, val forService: Service) {
    KRZYSIEK("Krzyśka", Service.INSTALACJA),
    GRZESIEK("Grześka", Service.OSPRZET),
}

enum class Status(val label: String) {
    ZAPYTANIE("Zapytanie"),
    WYCENA("Wycena"),
    UMOWIONE("Umówione"),
    W_TRAKCIE("W trakcie"),
    ZROBIONE("Zrobione"),
}

data class Client(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val phone: String = "",
    val address: String = "",
    val notes: String = "",
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

data class Job(
    val id: String = UUID.randomUUID().toString(),
    val clientId: String = "",
    val address: String = "",
    val services: Set<Service> = emptySet(),
    val done: Set<Service> = emptySet(),
    val scope: String = "",
    val start: LocalDate? = null,
    val days: Double = 1.0,
    val status: Status = Status.UMOWIONE,
    /** Cena netto w groszach. */
    val priceNet: Long? = null,
    val settled: Boolean = false,
    val materials: String = "",
    val materialsOrdered: Boolean = false,
    /** Pomocnik -> czy potwierdził. Brak wpisu = nie dzwonimy. */
    val helpers: Map<Helper, Boolean> = emptyMap(),
    /** Dzień faktycznego zakończenia. */
    val finishedOn: LocalDate? = null,
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
    /** Kto wpisał zlecenie i kto zmienił je jako ostatni (Marcin / Daniel). */
    val createdBy: String = "",
    val updatedBy: String = "",
    /** Usługa -> kto odhaczył jako zrobioną. */
    val doneBy: Map<String, String> = emptyMap(),
    /** Punkt wskazany na mapie (Google Maps / OpenStreetMap); gdy brak, używamy adresu. */
    val lat: Double? = null,
    val lon: Double? = null,
    /** Zlecenie obejmuje też soboty (sobota pracująca). */
    val saturday: Boolean = false,
    /** Kontakt przy oględzinach, zanim ktoś zostanie klientem (klient = ten, z kim się dogadaliśmy). */
    val contactName: String = "",
    val contactPhone: String = "",
)
