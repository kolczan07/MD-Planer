package pl.mdinstal.planer

data class CheckItem(val id: String, val text: String)

/** Listy kontrolne dla wszystkich typów prac oprócz instalacji domowej. */
val CHECKLISTS: Map<Service, List<CheckItem>> = mapOf(
    Service.OSPRZET to listOf(
        CheckItem("komplet", "Komplet osprzętu i ramek na miejscu"),
        CheckItem("napiecie", "Zasilanie wyłączone, brak napięcia sprawdzony"),
        CheckItem("montaz", "Gniazda i łączniki zamontowane"),
        CheckItem("przewody", "Przewody podłączone i dokręcone"),
        CheckItem("rcd", "Zabezpieczenia i różnicówki sprawdzone"),
        CheckItem("pomiary", "Pomiary wykonane"),
        CheckItem("sprzatanie", "Posprzątane, odbiór z klientem"),
    ),
    Service.BRAMA to listOf(
        CheckItem("konstrukcja", "Skrzydła, słupki i prowadnice sprawdzone"),
        CheckItem("naped", "Napęd zamontowany"),
        CheckItem("zasilanie", "Zasilanie i zabezpieczenie podłączone"),
        CheckItem("krancowki", "Krańcówki i siła ustawione"),
        CheckItem("fotokomorki", "Fotokomórki i lampa działają"),
        CheckItem("piloty", "Piloty zaprogramowane"),
        CheckItem("test", "Test zatrzymania przy przeszkodzie"),
        CheckItem("instruktaz", "Instruktaż dla klienta"),
    ),
    Service.DOMOFON to listOf(
        CheckItem("trasa", "Trasa przewodów sprawdzona"),
        CheckItem("panel", "Panel zewnętrzny zamontowany"),
        CheckItem("unifon", "Unifon / monitor zamontowany"),
        CheckItem("zasilacz", "Zasilacz i zamek / furtka podłączone"),
        CheckItem("programowanie", "Zaprogramowane (numery, klucze)"),
        CheckItem("test", "Test rozmowy i otwierania furtki"),
        CheckItem("instruktaz", "Instruktaż dla klienta"),
    ),
    Service.ALARM to listOf(
        CheckItem("centrala", "Centrala zamontowana, zasilanie i akumulator"),
        CheckItem("czujki", "Czujki zamontowane i podłączone"),
        CheckItem("manipulator", "Manipulator zamontowany"),
        CheckItem("syrena", "Sygnalizator podłączony"),
        CheckItem("programowanie", "Strefy i kody zaprogramowane"),
        CheckItem("test", "Test wszystkich czujek"),
        CheckItem("aplikacja", "Powiadomienia i aplikacja skonfigurowane"),
        CheckItem("instruktaz", "Instruktaż dla klienta"),
    ),
    Service.KAMERY to listOf(
        CheckItem("miejsca", "Miejsca i kąty ustalone z klientem"),
        CheckItem("okablowanie", "Okablowanie i zasilanie (PoE) gotowe"),
        CheckItem("montaz", "Kamery zamontowane"),
        CheckItem("rejestrator", "Rejestrator i dysk skonfigurowane"),
        CheckItem("ip", "Adresy IP i hasła ustawione"),
        CheckItem("podglad", "Podgląd w telefonie klienta działa"),
        CheckItem("nagrywanie", "Nagrywanie sprawdzone"),
        CheckItem("instruktaz", "Instruktaż dla klienta"),
    ),
    Service.POMPA to listOf(
        CheckItem("zasilanie", "Zasilanie i zabezpieczenia sprawdzone"),
        CheckItem("hydraulika", "Instalacja napełniona, ciśnienie w normie"),
        CheckItem("sterownik", "Sterownik i czujniki podłączone"),
        CheckItem("integracja", "Integracja (Sinum / Modbus) skonfigurowana"),
        CheckItem("parametry", "Parametry i krzywa grzewcza ustawione"),
        CheckItem("uruchomienie", "Uruchomienie i test pracy"),
        CheckItem("protokol", "Protokół uruchomienia wypełniony"),
        CheckItem("instruktaz", "Instruktaż dla klienta"),
    ),
    Service.OGLEDZINY to listOf(
        CheckItem("zakres", "Zakres prac ustalony z klientem"),
        CheckItem("trasy", "Trasy przewodów i miejsca montażu obejrzane"),
        CheckItem("rozdzielnia", "Rozdzielnica i zasilanie sprawdzone"),
        CheckItem("materialy", "Lista materiałów spisana"),
        CheckItem("cena", "Orientacyjna cena podana"),
        CheckItem("termin", "Termin realizacji uzgodniony"),
    ),
    Service.INNE to listOf(
        CheckItem("zakres", "Zakres prac uzgodniony"),
        CheckItem("wykonanie", "Prace wykonane"),
        CheckItem("test", "Test i sprawdzenie działania"),
        CheckItem("sprzatanie", "Posprzątane, odbiór z klientem"),
    ),
)

fun checkKey(service: Service, item: CheckItem) = "${service.name}:${item.id}"
