package com.jeffgicharu.karo.demo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The families of the public demo school, Mwangaza Academy. The ledger replays their history from this list
 * and the traffic simulator pays for them from it, so both always agree on who goes to the school.
 */
public final class DemoFamilies {

    private DemoFamilies() {}

    /** The demo's 48 families: the eight the documentation follows, and forty more. The same on every call. */
    public static List<DemoPupil> pupils() {
        List<DemoPupil> pupils = new ArrayList<>(List.of(
                new DemoPupil(
                        "MA-2023-0142",
                        "Achieng Otieno",
                        "Grade 7",
                        "East",
                        "Grace Otieno",
                        "0700000101",
                        "Mother",
                        "en",
                        List.of("LUNCH")),
                new DemoPupil(
                        "MA-2023-0157",
                        "Brian Kiprotich",
                        "Grade 7",
                        "East",
                        "Mary Kiprotich",
                        "0700000102",
                        "Mother",
                        "en",
                        List.of()),
                new DemoPupil(
                        "MA-2024-0031",
                        "Faith Wanjiru Mwangi",
                        "Grade 6",
                        "West",
                        "James Mwangi",
                        "0700000103",
                        "Father",
                        "en",
                        List.of("TRANSPORT")),
                new DemoPupil(
                        "MA-2024-0032",
                        "Kevin Mwangi",
                        "Grade 4",
                        "North",
                        "James Mwangi",
                        "0700000103",
                        "Father",
                        "en",
                        List.of("TRANSPORT")),
                new DemoPupil(
                        "MA-2022-0219",
                        "Halima Abdi",
                        "Grade 8",
                        "East",
                        "Amina Abdi",
                        "0700000104",
                        "Mother",
                        "sw",
                        List.of("LUNCH")),
                new DemoPupil(
                        "MA-2025-0008",
                        "Joy Chebet",
                        "Grade 1",
                        "South",
                        "Daniel Chebet",
                        "0700000105",
                        "Father",
                        "en",
                        List.of("TRANSPORT", "LUNCH")),
                new DemoPupil(
                        "MA-2023-0161",
                        "Wycliffe Ouma",
                        "Grade 7",
                        "East",
                        "Rose Ouma",
                        "0700000106",
                        "Mother",
                        "sw",
                        List.of()),
                new DemoPupil(
                        "MA-2024-0047",
                        "Natasha Njeri",
                        "Grade 6",
                        "West",
                        "Peter Njoroge",
                        "0700000107",
                        "Father",
                        "en",
                        List.of("LUNCH"))));
        String[] first = {
            "Amani", "Baraka", "Chepkoech", "Daudi", "Esther", "Fatuma", "Gideon", "Hellen", "Imani", "Jabari", "Kamau",
            "Lilian", "Mercy", "Nekesa", "Omondi", "Pendo", "Rehema", "Salim", "Tabitha", "Wanjiku", "Yusuf", "Zawadi",
            "Akinyi", "Brian", "Cynthia", "Dennis", "Eunice", "Felix", "Grace", "Hassan", "Ivy", "Joseph", "Kendi",
            "Lucy", "Moses", "Njeri", "Otieno", "Purity", "Ruth", "Stephen"
        };
        String[] family = {
            "Mutua", "Wekesa", "Kiprono", "Odhiambo", "Kariuki", "Hassan", "Njoroge", "Chelangat", "Mwende", "Ochieng",
            "Kimani", "Wambui", "Barasa", "Rotich", "Achieng", "Maina", "Juma", "Gathoni", "Kosgei", "Mwangi"
        };
        String[][] classes = {
            {"Grade 1", "South"},
            {"Grade 3", "North"},
            {"Grade 4", "North"},
            {"Grade 6", "West"},
            {"Grade 7", "East"},
            {"Grade 8", "East"}
        };
        var random = new Random(48);
        for (int i = 0; i < 40; i++) {
            String surname = family[i % family.length];
            String name = first[i] + " " + surname;
            String[] schoolClass = classes[i % classes.length];
            int grade = Integer.parseInt(schoolClass[0].replace("Grade ", ""));
            String admission = "MA-" + (2026 - grade + 1) + "-" + String.format("%04d", 201 + i * 3);
            boolean mother = random.nextBoolean();
            String guardianFirst = mother
                    ? new String[] {"Jane", "Sarah", "Mary", "Agnes", "Beatrice", "Catherine"}[i % 6]
                    : new String[] {"John", "Samuel", "Peter", "Joseph", "David", "Michael"}[i % 6];
            List<String> options = new ArrayList<>();
            if (random.nextInt(10) < 3) options.add("LUNCH");
            if (random.nextInt(10) < 3) options.add("TRANSPORT");
            String language = random.nextInt(10) < 3 ? "sw" : "en";
            if (i >= 20 && i < 26) {
                // Six families with two children here: the younger sibling shares the older one's guardian.
                DemoPupil sibling = pupils.get(8 + i - 20);
                pupils.add(new DemoPupil(
                        admission,
                        first[i] + " " + family[(i - 20) % family.length],
                        schoolClass[0],
                        schoolClass[1],
                        sibling.guardian(),
                        sibling.phone(),
                        sibling.relationship(),
                        sibling.language(),
                        options));
                continue;
            }
            pupils.add(new DemoPupil(
                    admission,
                    name,
                    schoolClass[0],
                    schoolClass[1],
                    guardianFirst + " " + surname,
                    "07000002" + String.format("%02d", i),
                    mother ? "Mother" : "Father",
                    language,
                    options));
        }
        return pupils;
    }
}
