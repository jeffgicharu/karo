package com.jeffgicharu.karo.ledger.setup;

import java.util.Locale;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/** Filters for the student list. Only the filters given are applied; the school is always one of them. */
final class StudentSearch {

    private StudentSearch() {}

    static Specification<StudentProfile> of(UUID schoolId, UUID classId, String text) {
        Specification<StudentProfile> spec = (root, query, cb) -> cb.equal(root.get("schoolId"), schoolId);
        if (classId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("classId"), classId));
        }
        if (text != null && !text.isBlank()) {
            String pattern = "%"
                    + text.trim().toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("fullName")), pattern, '\\'),
                    cb.like(cb.lower(root.get("admissionNumber")), pattern, '\\')));
        }
        return spec;
    }
}
