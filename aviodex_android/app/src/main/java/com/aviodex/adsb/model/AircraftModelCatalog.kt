package com.aviodex.adsb.model

import com.aviodex.adsb.ui.AppLanguage

enum class Rarity(val label: String, val labelEn: String, val colorHex: Long) {
    COMMON("Común", "Common", 0xFF38BDF8),
    UNCOMMON("Poco común", "Uncommon", 0xFF34D399),
    RARE("Raro", "Rare", 0xFFA78BFA),
    EPIC("Épico", "Epic", 0xFFF59E0B),
    LEGENDARY("Legendario", "Legendary", 0xFFFB7185);

    fun labelFor(lang: AppLanguage): String = if (lang == AppLanguage.EN) labelEn else label
}

enum class SilhouetteType {
    NARROWBODY,
    WIDEBODY,
    QUADJET,
    REGIONAL,
    TURBOPROP,
    BIZJET,
    LIGHT_PROP,
    MILITARY,
    HELICOPTER
}

data class AircraftModelSpec(
    val typeCode: String,
    val name: String,
    val manufacturer: String,
    val rarity: Rarity,
    val silhouette: SilhouetteType,
    val engines: String,
    val cruiseKt: Int,
    val rangeKm: Int,
    val wingspanM: String,
    val pax: String
) {
    fun paxFor(lang: AppLanguage): String {
        if (lang == AppLanguage.ES) return pax
        return pax
            .replace("Carga especial", "Special cargo")
            .replace("Carga", "Cargo")
            .replace("Militar", "Military")
            .replace("Aéreo", "Airborne")
    }
}

object AircraftModelCatalog {
    val models: List<AircraftModelSpec> = listOf(
        // Airbus Narrowbody & A220
        AircraftModelSpec("A318", "Airbus A318", "Airbus", Rarity.RARE, SilhouetteType.NARROWBODY, "2x CFM56 / PW6000", 450, 5750, "34.1 m", "107-132"),
        AircraftModelSpec("A319", "Airbus A319", "Airbus", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x CFM56 / IAE V2500", 454, 6950, "35.8 m", "124-156"),
        AircraftModelSpec("A320", "Airbus A320", "Airbus", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x CFM56 / IAE V2500", 454, 6100, "35.8 m", "150-186"),
        AircraftModelSpec("A20N", "Airbus A320neo", "Airbus", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x LEAP-1A / PW1100G", 454, 6300, "35.8 m", "150-194"),
        AircraftModelSpec("A321", "Airbus A321", "Airbus", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x CFM56 / IAE V2500", 454, 5950, "35.8 m", "185-236"),
        AircraftModelSpec("A21N", "Airbus A321neo / XLR", "Airbus", Rarity.UNCOMMON, SilhouetteType.NARROWBODY, "2x LEAP-1A / PW1100G", 454, 8700, "35.8 m", "180-244"),
        AircraftModelSpec("BCS1", "Airbus A220-100", "Airbus", Rarity.UNCOMMON, SilhouetteType.NARROWBODY, "2x PW1500G", 447, 6390, "35.1 m", "100-135"),
        AircraftModelSpec("BCS3", "Airbus A220-300", "Airbus", Rarity.UNCOMMON, SilhouetteType.NARROWBODY, "2x PW1500G", 447, 6297, "35.1 m", "120-160"),

        // Airbus Widebody & Special
        AircraftModelSpec("A306", "Airbus A300-600", "Airbus", Rarity.EPIC, SilhouetteType.WIDEBODY, "2x CF6 / PW4000", 448, 7500, "44.8 m", "Carga / 266"),
        AircraftModelSpec("A332", "Airbus A330-200", "Airbus", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x CF6 / PW4000 / Trent 700", 470, 13450, "60.3 m", "247-406"),
        AircraftModelSpec("A333", "Airbus A330-300", "Airbus", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x CF6 / PW4000 / Trent 700", 470, 11750, "60.3 m", "277-440"),
        AircraftModelSpec("A338", "Airbus A330-800neo", "Airbus", Rarity.EPIC, SilhouetteType.WIDEBODY, "2x Trent 7000", 475, 15094, "64.0 m", "257-406"),
        AircraftModelSpec("A339", "Airbus A330-900neo", "Airbus", Rarity.RARE, SilhouetteType.WIDEBODY, "2x Trent 7000", 475, 13334, "64.0 m", "287-440"),
        AircraftModelSpec("A343", "Airbus A340-300", "Airbus", Rarity.EPIC, SilhouetteType.QUADJET, "4x CFM56-5C", 470, 13500, "60.3 m", "295-440"),
        AircraftModelSpec("A346", "Airbus A340-600", "Airbus", Rarity.EPIC, SilhouetteType.QUADJET, "4x Trent 556", 475, 14450, "63.5 m", "326-475"),
        AircraftModelSpec("A359", "Airbus A350-900", "Airbus", Rarity.RARE, SilhouetteType.WIDEBODY, "2x Trent XWB-84", 488, 15000, "64.8 m", "300-350"),
        AircraftModelSpec("A35K", "Airbus A350-1000", "Airbus", Rarity.RARE, SilhouetteType.WIDEBODY, "2x Trent XWB-97", 488, 16100, "64.8 m", "350-410"),
        AircraftModelSpec("A388", "Airbus A380-800", "Airbus", Rarity.LEGENDARY, SilhouetteType.QUADJET, "4x Trent 900 / GP7200", 490, 14800, "79.8 m", "525-853"),
        AircraftModelSpec("A3ST", "Airbus Beluga", "Airbus", Rarity.LEGENDARY, SilhouetteType.WIDEBODY, "2x CF6-80C2", 420, 4632, "44.8 m", "Carga especial"),
        AircraftModelSpec("A337", "Airbus BelugaXL", "Airbus", Rarity.LEGENDARY, SilhouetteType.WIDEBODY, "2x Trent 700", 450, 4074, "60.3 m", "Carga especial"),

        // Boeing Narrowbody
        AircraftModelSpec("B733", "Boeing 737-300", "Boeing", Rarity.RARE, SilhouetteType.NARROWBODY, "2x CFM56-3", 430, 4176, "28.9 m", "126-149"),
        AircraftModelSpec("B734", "Boeing 737-400", "Boeing", Rarity.RARE, SilhouetteType.NARROWBODY, "2x CFM56-3", 430, 3815, "28.9 m", "147-168"),
        AircraftModelSpec("B737", "Boeing 737-700", "Boeing", Rarity.UNCOMMON, SilhouetteType.NARROWBODY, "2x CFM56-7B", 453, 5570, "35.8 m", "126-149"),
        AircraftModelSpec("B37M", "Boeing 737 MAX 7", "Boeing", Rarity.RARE, SilhouetteType.NARROWBODY, "2x LEAP-1B", 453, 7040, "35.9 m", "138-172"),
        AircraftModelSpec("B738", "Boeing 737-800", "Boeing", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x CFM56-7B", 453, 5436, "35.8 m", "162-189"),
        AircraftModelSpec("B38M", "Boeing 737 MAX 8", "Boeing", Rarity.COMMON, SilhouetteType.NARROWBODY, "2x LEAP-1B", 453, 6570, "35.9 m", "162-210"),
        AircraftModelSpec("B739", "Boeing 737-900ER", "Boeing", Rarity.UNCOMMON, SilhouetteType.NARROWBODY, "2x CFM56-7B", 453, 5460, "35.8 m", "178-220"),
        AircraftModelSpec("B39M", "Boeing 737 MAX 9", "Boeing", Rarity.RARE, SilhouetteType.NARROWBODY, "2x LEAP-1B", 453, 6570, "35.9 m", "178-220"),
        AircraftModelSpec("B3XM", "Boeing 737 MAX 10", "Boeing", Rarity.EPIC, SilhouetteType.NARROWBODY, "2x LEAP-1B", 453, 5740, "35.9 m", "188-230"),

        // Boeing Widebody, 757 & Other Airliners
        AircraftModelSpec("B744", "Boeing 747-400", "Boeing", Rarity.EPIC, SilhouetteType.QUADJET, "4x CF6 / PW4000 / RB211", 493, 13450, "64.4 m", "416-524"),
        AircraftModelSpec("B748", "Boeing 747-8", "Boeing", Rarity.LEGENDARY, SilhouetteType.QUADJET, "4x GEnx-2B67", 495, 14815, "68.4 m", "467 / Carga"),
        AircraftModelSpec("B752", "Boeing 757-200", "Boeing", Rarity.RARE, SilhouetteType.NARROWBODY, "2x RB211 / PW2000", 460, 7250, "38.1 m", "200-239"),
        AircraftModelSpec("B753", "Boeing 757-300", "Boeing", Rarity.EPIC, SilhouetteType.NARROWBODY, "2x RB211 / PW2000", 460, 6295, "38.1 m", "243-295"),
        AircraftModelSpec("B762", "Boeing 767-200", "Boeing", Rarity.RARE, SilhouetteType.WIDEBODY, "2x CF6 / JT9D", 458, 7130, "47.6 m", "Carga / 216"),
        AircraftModelSpec("B763", "Boeing 767-300ER", "Boeing", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x CF6 / PW4000 / RB211", 460, 11070, "47.6 m", "218-350"),
        AircraftModelSpec("B764", "Boeing 767-400ER", "Boeing", Rarity.RARE, SilhouetteType.WIDEBODY, "2x CF6-80C2", 460, 10415, "51.9 m", "245-375"),
        AircraftModelSpec("B772", "Boeing 777-200ER", "Boeing", Rarity.RARE, SilhouetteType.WIDEBODY, "2x GE90 / Trent 800", 482, 13080, "60.9 m", "301-440"),
        AircraftModelSpec("B77L", "Boeing 777F / 200LR", "Boeing", Rarity.RARE, SilhouetteType.WIDEBODY, "2x GE90-110B", 482, 15843, "64.8 m", "Carga / 317"),
        AircraftModelSpec("B77W", "Boeing 777-300ER", "Boeing", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x GE90-115B", 485, 13650, "64.8 m", "365-550"),
        AircraftModelSpec("B788", "Boeing 787-8 Dreamliner", "Boeing", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x GEnx / Trent 1000", 488, 13530, "60.1 m", "248"),
        AircraftModelSpec("B789", "Boeing 787-9 Dreamliner", "Boeing", Rarity.UNCOMMON, SilhouetteType.WIDEBODY, "2x GEnx / Trent 1000", 488, 14010, "60.1 m", "296"),
        AircraftModelSpec("B78X", "Boeing 787-10 Dreamliner", "Boeing", Rarity.RARE, SilhouetteType.WIDEBODY, "2x GEnx / Trent 1000", 488, 11730, "60.1 m", "336"),
        AircraftModelSpec("MD11", "McDonnell Douglas MD-11", "McDonnell Douglas", Rarity.EPIC, SilhouetteType.WIDEBODY, "3x CF6 / PW4000", 473, 12455, "51.7 m", "Carga / 298"),
        AircraftModelSpec("C919", "COMAC C919", "COMAC", Rarity.LEGENDARY, SilhouetteType.NARROWBODY, "2x LEAP-1C", 450, 5555, "35.8 m", "158-192"),

        // Regional Jets & Turboprops
        AircraftModelSpec("E145", "Embraer ERJ-145", "Embraer", Rarity.RARE, SilhouetteType.REGIONAL, "2x AE 3007A", 430, 2873, "20.0 m", "50"),
        AircraftModelSpec("E170", "Embraer E170", "Embraer", Rarity.UNCOMMON, SilhouetteType.REGIONAL, "2x CF34-8E", 447, 3982, "26.0 m", "66-78"),
        AircraftModelSpec("E175", "Embraer E175", "Embraer", Rarity.UNCOMMON, SilhouetteType.REGIONAL, "2x CF34-8E", 447, 4074, "26.0 m", "76-88"),
        AircraftModelSpec("E190", "Embraer E190", "Embraer", Rarity.COMMON, SilhouetteType.REGIONAL, "2x CF34-10E", 447, 4537, "28.7 m", "96-114"),
        AircraftModelSpec("E195", "Embraer E195", "Embraer", Rarity.COMMON, SilhouetteType.REGIONAL, "2x CF34-10E", 447, 4260, "28.7 m", "100-124"),
        AircraftModelSpec("E290", "Embraer E190-E2", "Embraer", Rarity.RARE, SilhouetteType.REGIONAL, "2x PW1900G", 447, 5278, "33.7 m", "97-114"),
        AircraftModelSpec("E295", "Embraer E195-E2", "Embraer", Rarity.RARE, SilhouetteType.REGIONAL, "2x PW1900G", 447, 4815, "35.1 m", "120-146"),
        AircraftModelSpec("CRJ2", "Bombardier CRJ-200", "Bombardier", Rarity.UNCOMMON, SilhouetteType.REGIONAL, "2x CF34-3B1", 424, 3148, "21.2 m", "50"),
        AircraftModelSpec("CRJ7", "Bombardier CRJ-700", "Bombardier", Rarity.UNCOMMON, SilhouetteType.REGIONAL, "2x CF34-8C5", 447, 2553, "23.2 m", "66-78"),
        AircraftModelSpec("CRJ9", "Bombardier CRJ-900", "Bombardier", Rarity.UNCOMMON, SilhouetteType.REGIONAL, "2x CF34-8C5", 447, 2876, "24.8 m", "76-90"),
        AircraftModelSpec("CRJX", "Bombardier CRJ-1000", "Bombardier", Rarity.COMMON, SilhouetteType.REGIONAL, "2x CF34-8C5A1", 447, 3004, "26.2 m", "100-104"),
        AircraftModelSpec("AT45", "ATR 42-500", "ATR", Rarity.RARE, SilhouetteType.TURBOPROP, "2x PW127E", 300, 1326, "24.6 m", "48"),
        AircraftModelSpec("AT46", "ATR 42-600", "ATR", Rarity.RARE, SilhouetteType.TURBOPROP, "2x PW127M", 300, 1345, "24.6 m", "48"),
        AircraftModelSpec("AT72", "ATR 72-500", "ATR", Rarity.COMMON, SilhouetteType.TURBOPROP, "2x PW127F", 275, 1528, "27.1 m", "68-74"),
        AircraftModelSpec("AT76", "ATR 72-600", "ATR", Rarity.COMMON, SilhouetteType.TURBOPROP, "2x PW127M", 275, 1370, "27.1 m", "68-78"),
        AircraftModelSpec("DH8D", "Dash 8 Q400", "De Havilland", Rarity.UNCOMMON, SilhouetteType.TURBOPROP, "2x PW150A", 360, 2040, "28.4 m", "78-90"),
        AircraftModelSpec("TBM9", "Daher TBM 900/960", "Daher", Rarity.RARE, SilhouetteType.TURBOPROP, "1x PT6E-66XT", 330, 3204, "12.8 m", "6"),

        // Business Jets
        AircraftModelSpec("C56X", "Cessna Citation Excel/XLS", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x PW545", 441, 3889, "17.2 m", "8-12"),
        AircraftModelSpec("C680", "Cessna Citation Sovereign", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x PW306C", 460, 5926, "22.0 m", "9-12"),
        AircraftModelSpec("C68A", "Cessna Citation Latitude", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x PW306D1", 446, 5000, "22.1 m", "9"),
        AircraftModelSpec("C700", "Cessna Citation Longitude", "Cessna", Rarity.EPIC, SilhouetteType.BIZJET, "2x HTF7700L", 483, 6482, "21.0 m", "12"),
        AircraftModelSpec("C25A", "Cessna Citation CJ2", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x FJ44-2C", 418, 2987, "15.2 m", "6-9"),
        AircraftModelSpec("C25B", "Cessna Citation CJ3", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x FJ44-3A", 416, 3778, "16.3 m", "7-9"),
        AircraftModelSpec("C25C", "Cessna Citation CJ4", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x FJ44-4A", 451, 4009, "15.5 m", "10"),
        AircraftModelSpec("C525", "Cessna CitationJet", "Cessna", Rarity.RARE, SilhouetteType.BIZJET, "2x FJ44", 389, 2400, "14.3 m", "5-7"),
        AircraftModelSpec("E55P", "Embraer Phenom 300", "Embraer", Rarity.RARE, SilhouetteType.BIZJET, "2x PW535E", 464, 3723, "15.9 m", "6-10"),
        AircraftModelSpec("E550", "Embraer Praetor 600", "Embraer", Rarity.EPIC, SilhouetteType.BIZJET, "2x HTF7500E", 466, 7441, "21.5 m", "12"),
        AircraftModelSpec("PC24", "Pilatus PC-24", "Pilatus", Rarity.EPIC, SilhouetteType.BIZJET, "2x FJ44-4A", 440, 3704, "17.0 m", "8-10"),
        AircraftModelSpec("HDJT", "HondaJet HA-420", "Honda Aircraft", Rarity.EPIC, SilhouetteType.BIZJET, "2x HF120", 422, 2661, "12.1 m", "6-7"),
        AircraftModelSpec("H25B", "Hawker 800XP / 900XP", "Hawker", Rarity.RARE, SilhouetteType.BIZJET, "2x TFE731-5BR", 447, 4890, "15.7 m", "8"),
        AircraftModelSpec("CL35", "Challenger 350", "Bombardier", Rarity.RARE, SilhouetteType.BIZJET, "2x HTF7350", 470, 5926, "21.0 m", "8-10"),
        AircraftModelSpec("CL60", "Challenger 600/650", "Bombardier", Rarity.RARE, SilhouetteType.BIZJET, "2x CF34-3B", 470, 7408, "19.6 m", "10-12"),
        AircraftModelSpec("GLEX", "Bombardier Global Express", "Bombardier", Rarity.EPIC, SilhouetteType.BIZJET, "2x BR710", 488, 11112, "28.7 m", "14-19"),
        AircraftModelSpec("GL7T", "Bombardier Global 7500", "Bombardier", Rarity.LEGENDARY, SilhouetteType.BIZJET, "2x Passport 20", 516, 14260, "31.7 m", "19"),
        AircraftModelSpec("G280", "Gulfstream G280", "Gulfstream", Rarity.RARE, SilhouetteType.BIZJET, "2x HTF7250G", 482, 6667, "19.2 m", "10"),
        AircraftModelSpec("GLF5", "Gulfstream G550", "Gulfstream", Rarity.EPIC, SilhouetteType.BIZJET, "2x BR710", 488, 12501, "28.5 m", "14-19"),
        AircraftModelSpec("GLF6", "Gulfstream G650", "Gulfstream", Rarity.EPIC, SilhouetteType.BIZJET, "2x BR725", 516, 13890, "30.4 m", "11-18"),
        AircraftModelSpec("GA7C", "Gulfstream G700", "Gulfstream", Rarity.LEGENDARY, SilhouetteType.BIZJET, "2x Pearl 700", 516, 14353, "31.4 m", "19"),
        AircraftModelSpec("FA7X", "Dassault Falcon 7X", "Dassault", Rarity.EPIC, SilhouetteType.BIZJET, "3x PW307A", 488, 11019, "26.2 m", "12-16"),
        AircraftModelSpec("FA8X", "Dassault Falcon 8X", "Dassault", Rarity.EPIC, SilhouetteType.BIZJET, "3x PW307D", 488, 11945, "26.3 m", "12-16"),
        AircraftModelSpec("F2TH", "Dassault Falcon 2000", "Dassault", Rarity.RARE, SilhouetteType.BIZJET, "2x PW308C", 470, 7408, "21.4 m", "8-10"),

        // General Aviation
        AircraftModelSpec("C172", "Cessna 172 Skyhawk", "Cessna", Rarity.UNCOMMON, SilhouetteType.LIGHT_PROP, "1x Lycoming IO-360", 122, 1185, "11.0 m", "4"),
        AircraftModelSpec("C182", "Cessna 182 Skylane", "Cessna", Rarity.UNCOMMON, SilhouetteType.LIGHT_PROP, "1x Lycoming IO-540", 145, 1722, "11.0 m", "4"),
        AircraftModelSpec("C208", "Cessna 208 Caravan", "Cessna", Rarity.RARE, SilhouetteType.TURBOPROP, "1x PT6A-114A", 186, 1982, "15.9 m", "9-14"),
        AircraftModelSpec("P28A", "Piper PA-28 Cherokee", "Piper", Rarity.UNCOMMON, SilhouetteType.LIGHT_PROP, "1x Lycoming O-360", 125, 1139, "10.7 m", "4"),
        AircraftModelSpec("DA40", "Diamond DA40", "Diamond", Rarity.RARE, SilhouetteType.LIGHT_PROP, "1x Austro AE300", 142, 1341, "11.9 m", "4"),
        AircraftModelSpec("DA42", "Diamond DA42 Twin Star", "Diamond", Rarity.RARE, SilhouetteType.LIGHT_PROP, "2x Austro AE300", 176, 2250, "13.5 m", "4"),
        AircraftModelSpec("DA62", "Diamond DA62", "Diamond", Rarity.RARE, SilhouetteType.LIGHT_PROP, "2x Austro AE330", 192, 2380, "14.6 m", "5-7"),
        AircraftModelSpec("SR22", "Cirrus SR22", "Cirrus", Rarity.RARE, SilhouetteType.LIGHT_PROP, "1x Continental IO-550", 183, 1943, "11.7 m", "4-5"),
        AircraftModelSpec("PC12", "Pilatus PC-12", "Pilatus", Rarity.RARE, SilhouetteType.TURBOPROP, "1x PT6A-67P", 290, 3417, "16.3 m", "9"),
        AircraftModelSpec("BE20", "Beechcraft King Air 200", "Beechcraft", Rarity.RARE, SilhouetteType.TURBOPROP, "2x PT6A-42", 289, 3338, "16.6 m", "7-10"),

        // Military & Special Missions
        AircraftModelSpec("A400", "Airbus A400M Atlas", "Airbus Defence", Rarity.EPIC, SilhouetteType.MILITARY, "4x TP400-D6", 422, 8700, "42.4 m", "Transporte militar"),
        AircraftModelSpec("C130", "Lockheed C-130 Hercules", "Lockheed", Rarity.EPIC, SilhouetteType.MILITARY, "4x T56 / AE2100", 320, 3800, "40.4 m", "Transporte militar"),
        AircraftModelSpec("C30J", "C-130J Super Hercules", "Lockheed Martin", Rarity.EPIC, SilhouetteType.MILITARY, "4x AE 2100D3", 362, 5250, "40.4 m", "Transporte militar"),
        AircraftModelSpec("C17", "Boeing C-17 Globemaster III", "Boeing", Rarity.LEGENDARY, SilhouetteType.MILITARY, "4x F117-PW-100", 450, 4480, "51.8 m", "Transporte pesado"),
        AircraftModelSpec("A124", "Antonov An-124 Ruslan", "Antonov", Rarity.LEGENDARY, SilhouetteType.MILITARY, "4x D-18T", 435, 5200, "73.3 m", "Carga estratégica"),
        AircraftModelSpec("CL2T", "Canadair CL-415 / 515", "De Havilland", Rarity.EPIC, SilhouetteType.TURBOPROP, "2x PW123AF", 180, 2443, "28.6 m", "Hidroavión apaga-fuegos"),
        AircraftModelSpec("C295", "Airbus C295", "Airbus Defence", Rarity.RARE, SilhouetteType.MILITARY, "2x PW127G", 260, 4500, "25.8 m", "Transporte táctico"),
        AircraftModelSpec("EUFI", "Eurofighter Typhoon", "Eurofighter", Rarity.LEGENDARY, SilhouetteType.MILITARY, "2x EJ200", 1150, 2900, "10.9 m", "Caza"),
        AircraftModelSpec("F18", "F/A-18 Hornet", "McDonnell Douglas", Rarity.LEGENDARY, SilhouetteType.MILITARY, "2x F404", 1030, 2000, "12.3 m", "Caza"),
        AircraftModelSpec("F35", "Lockheed Martin F-35", "Lockheed Martin", Rarity.LEGENDARY, SilhouetteType.MILITARY, "1x F135", 1040, 2200, "10.7 m", "Caza furtivo"),
        AircraftModelSpec("RFAL", "Dassault Rafale", "Dassault", Rarity.LEGENDARY, SilhouetteType.MILITARY, "2x M88-2", 1030, 3700, "10.9 m", "Caza"),
        AircraftModelSpec("K35R", "Boeing KC-135 Stratotanker", "Boeing", Rarity.LEGENDARY, SilhouetteType.MILITARY, "4x CFM56-2", 460, 2419, "39.9 m", "Cisterna"),

        // Helicopters
        AircraftModelSpec("EC35", "Airbus H135 / EC135", "Airbus Helicopters", Rarity.RARE, SilhouetteType.HELICOPTER, "2x Arrius / PW206B", 137, 635, "10.2 m rotor", "Helicóptero"),
        AircraftModelSpec("EC45", "Airbus H145 / EC145", "Airbus Helicopters", Rarity.RARE, SilhouetteType.HELICOPTER, "2x Arriel 2E", 134, 650, "11.0 m rotor", "Helicóptero"),
        AircraftModelSpec("H160", "Airbus H160", "Airbus Helicopters", Rarity.EPIC, SilhouetteType.HELICOPTER, "2x Arrano 1A", 155, 890, "13.4 m rotor", "Helicóptero"),
        AircraftModelSpec("AW39", "Leonardo AW139", "Leonardo", Rarity.RARE, SilhouetteType.HELICOPTER, "2x PT6C-67C", 165, 1061, "13.8 m rotor", "Helicóptero"),
        AircraftModelSpec("S92", "Sikorsky S-92", "Sikorsky", Rarity.EPIC, SilhouetteType.HELICOPTER, "2x CT7-8A", 151, 999, "17.2 m rotor", "SAR / Offshore"),
        AircraftModelSpec("B412", "Bell 412", "Bell", Rarity.RARE, SilhouetteType.HELICOPTER, "2x PT6T-3D", 122, 980, "14.0 m rotor", "Helicóptero"),
        AircraftModelSpec("NH90", "NHIndustries NH90", "NHIndustries", Rarity.EPIC, SilhouetteType.HELICOPTER, "2x RTM322 / T700", 162, 800, "16.3 m rotor", "Militar / SAR")
    )

    private val byCode: Map<String, AircraftModelSpec> = models.associateBy { it.typeCode }

    fun lookup(typeCode: String?): AircraftModelSpec? {
        if (typeCode.isNullOrBlank()) return null
        return byCode[typeCode.trim().uppercase()]
    }

    fun fallbackSpec(typeCode: String, typeName: String?, manufacturer: String?): AircraftModelSpec {
        val cleanCode = typeCode.trim().uppercase()
        val display = typeName?.takeIf { it.isNotBlank() } ?: cleanCode
        val mfr = manufacturer?.takeIf { it.isNotBlank() } ?: "Aeronave"
        return AircraftModelSpec(
            typeCode = cleanCode,
            name = display,
            manufacturer = mfr,
            rarity = Rarity.UNCOMMON,
            silhouette = SilhouetteType.NARROWBODY,
            engines = "—",
            cruiseKt = 0,
            rangeKm = 0,
            wingspanM = "—",
            pax = "—"
        )
    }
}
