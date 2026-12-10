package com.jeffgicharu.karo.ledger.setup;

import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Classes, terms, fee items and fee structures for one school. */
@Service
public class SchoolSetup {

    private static final java.time.format.DateTimeFormatter DAY =
            java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.UK);

    private final SchoolClasses classes;
    private final AcademicTerms terms;
    private final FeeItems feeItems;
    private final FeeStructures feeStructures;

    private final AuditTrail audit;

    public SchoolSetup(
            SchoolClasses classes,
            AcademicTerms terms,
            FeeItems feeItems,
            FeeStructures feeStructures,
            AuditTrail audit) {
        this.audit = audit;
        this.classes = classes;
        this.terms = terms;
        this.feeItems = feeItems;
        this.feeStructures = feeStructures;
    }

    @Transactional(readOnly = true)
    public List<SchoolClass> classes(UUID schoolId) {
        return classes.findBySchoolIdOrderByNameAscStreamAsc(schoolId);
    }

    /** Returns the class with this name and stream, creating it if the school does not have it yet. */
    @Transactional
    public SchoolClass classNamed(UUID schoolId, String name, String stream) {
        if (name == null || name.isBlank()) {
            throw new SetupRuleException("A class needs a name");
        }
        String normalisedStream = stream == null || stream.isBlank() ? null : stream.trim();
        var existing = normalisedStream == null
                ? classes.findBySchoolIdAndNameIgnoreCaseAndStreamIsNull(schoolId, name.trim())
                : classes.findBySchoolIdAndNameIgnoreCaseAndStreamIgnoreCase(schoolId, name.trim(), normalisedStream);
        return existing.orElseGet(() -> classes.saveAndFlush(new SchoolClass(schoolId, name, normalisedStream)));
    }

    @Transactional(readOnly = true)
    public SchoolClass schoolClass(UUID schoolId, UUID classId) {
        return classes.findByIdAndSchoolId(classId, schoolId).orElseThrow(() -> new NotFoundException("Class"));
    }

    @Transactional(readOnly = true)
    public List<AcademicTerm> terms(UUID schoolId) {
        return terms.findBySchoolIdOrderByStartsOnDesc(schoolId);
    }

    @Transactional
    public AcademicTerm createTerm(UUID schoolId, String name, LocalDate startsOn, LocalDate endsOn) {
        AcademicTerm term = terms.save(new AcademicTerm(schoolId, name, startsOn, endsOn));
        audit.record(
                schoolId,
                AuditAction.TERM_CREATED,
                "TERM",
                term.id(),
                term.name() + " created: " + DAY.format(startsOn) + " to " + DAY.format(endsOn),
                null,
                null);
        return term;
    }

    @Transactional(readOnly = true)
    public AcademicTerm term(UUID schoolId, UUID termId) {
        return terms.findByIdAndSchoolId(termId, schoolId).orElseThrow(() -> new NotFoundException("Term"));
    }

    @Transactional(readOnly = true)
    public List<FeeItem> feeItems(UUID schoolId) {
        return feeItems.findBySchoolIdOrderByCodeAsc(schoolId);
    }

    @Transactional
    public FeeItem createFeeItem(UUID schoolId, String code, String name, boolean optional) {
        if (feeItems.findBySchoolIdAndCode(schoolId, code.trim().toUpperCase(java.util.Locale.ROOT))
                .isPresent()) {
            throw new SetupRuleException("The school already has a fee item with code " + code);
        }
        return feeItems.saveAndFlush(new FeeItem(schoolId, code, name, optional));
    }

    @Transactional(readOnly = true)
    public List<FeeStructure> feeStructures(UUID schoolId, UUID termId) {
        return feeStructures.findBySchoolIdAndTermId(schoolId, termId);
    }

    /**
     * Sets what each fee item costs for a class in a term. Invoices already issued are not changed; a
     * correction to an issued invoice is a credit or a further charge.
     */
    @Transactional
    public FeeStructure setFeeStructure(UUID schoolId, UUID termId, UUID classId, Map<UUID, Long> amounts) {
        term(schoolId, termId);
        schoolClass(schoolId, classId);
        var known = feeItems.findBySchoolIdAndIdIn(schoolId, amounts.keySet());
        if (known.size() != new HashSet<>(amounts.keySet()).size()) {
            throw new NotFoundException("Fee item");
        }
        FeeStructure structure = feeStructures
                .findBySchoolIdAndTermIdAndClassId(schoolId, termId, classId)
                .orElseGet(() -> new FeeStructure(schoolId, termId, classId));
        structure.setAmounts(amounts);
        FeeStructure saved = feeStructures.save(structure);
        long everyone = known.stream()
                .filter(item -> !item.optional())
                .mapToLong(item -> amounts.get(item.id()))
                .sum();
        String optional = known.stream()
                .filter(FeeItem::optional)
                .map(item -> item.name() + " " + AuditTrail.kes(amounts.get(item.id())))
                .collect(java.util.stream.Collectors.joining(", "));
        audit.record(
                schoolId,
                AuditAction.FEE_STRUCTURE_SET,
                "TERM",
                termId,
                "Fees for " + schoolClass(schoolId, classId).displayName() + " in "
                        + term(schoolId, termId).name()
                        + ": " + AuditTrail.kes(everyone) + " for every student"
                        + (optional.isEmpty() ? "" : ", plus optional " + optional),
                java.util.Map.of("classId", classId),
                null);
        return saved;
    }
}
