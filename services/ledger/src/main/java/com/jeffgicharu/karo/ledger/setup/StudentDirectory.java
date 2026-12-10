package com.jeffgicharu.karo.ledger.setup;

import com.jeffgicharu.karo.ledger.application.StudentRegistration;
import com.jeffgicharu.karo.ledger.audit.AuditAction;
import com.jeffgicharu.karo.ledger.audit.AuditTrail;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enrolling, finding and updating students and their guardians. */
@Service
public class StudentDirectory {

    private final StudentProfiles students;
    private final Guardians guardians;
    private final SchoolSetup setup;
    private final StudentRegistration registration;
    private final JdbcClient jdbc;
    private final AuditTrail audit;

    public StudentDirectory(
            StudentProfiles students,
            Guardians guardians,
            SchoolSetup setup,
            StudentRegistration registration,
            JdbcClient jdbc,
            AuditTrail audit) {
        this.audit = audit;
        this.students = students;
        this.guardians = guardians;
        this.setup = setup;
        this.registration = registration;
        this.jdbc = jdbc;
    }

    /**
     * Enrols a new student, or updates the one with this admission number.
     *
     * @return whether a new student was created
     */
    @Transactional
    public boolean enrolOrUpdate(UUID schoolId, Enrolment enrolment) {
        UUID classId = enrolment.className() == null
                ? null
                : setup.classNamed(schoolId, enrolment.className(), enrolment.stream())
                        .id();
        var existing = students.findBySchoolIdAndAdmissionNumber(
                schoolId, enrolment.admissionNumber().trim());
        UUID studentId;
        boolean created;
        if (existing.isPresent()) {
            existing.get().update(enrolment.fullName(), classId);
            studentId = existing.get().id();
            created = false;
        } else {
            studentId = registration
                    .register(schoolId, enrolment.admissionNumber(), enrolment.fullName(), classId)
                    .id();
            created = true;
        }
        boolean primary = true;
        for (GuardianDetails details : enrolment.guardians()) {
            Guardian guardian = guardianFor(schoolId, details);
            link(studentId, guardian.id(), primary);
            primary = false;
        }
        setOptionalItems(schoolId, studentId, enrolment.optionalItemCodes());
        audit.record(
                schoolId,
                created ? AuditAction.STUDENT_ENROLLED : AuditAction.STUDENT_UPDATED,
                "STUDENT",
                studentId,
                (created ? "Enrolled " : "Updated ") + enrolment.fullName().trim() + " ("
                        + enrolment.admissionNumber().trim() + ")",
                null,
                null);
        return created;
    }

    @Transactional(readOnly = true)
    public Page<StudentProfile> search(UUID schoolId, UUID classId, String search, Pageable page) {
        var sorted = org.springframework.data.domain.PageRequest.of(
                page.getPageNumber(), page.getPageSize(), org.springframework.data.domain.Sort.by("fullName"));
        return students.findAll(StudentSearch.of(schoolId, classId, search), sorted);
    }

    @Transactional(readOnly = true)
    public StudentProfile student(UUID schoolId, UUID studentId) {
        return students.findByIdAndSchoolId(studentId, schoolId).orElseThrow(() -> new NotFoundException("Student"));
    }

    @Transactional(readOnly = true)
    public List<GuardianView> guardiansOf(UUID schoolId, UUID studentId) {
        return jdbc.sql("""
                        select g.id, g.full_name, g.phone, g.relationship, g.sms_language, sg.is_primary
                        from student_guardian sg join guardian g on g.id = sg.guardian_id
                        where sg.student_id = :studentId and g.school_id = :schoolId
                        order by sg.is_primary desc, g.full_name
                        """)
                .param("studentId", studentId)
                .param("schoolId", schoolId)
                .query((rs, n) -> new GuardianView(
                        rs.getObject("id", UUID.class),
                        rs.getString("full_name"),
                        rs.getString("phone"),
                        rs.getString("relationship"),
                        rs.getString("sms_language"),
                        rs.getBoolean("is_primary")))
                .list();
    }

    private Guardian guardianFor(UUID schoolId, GuardianDetails details) {
        PhoneNumber phone = PhoneNumber.parse(details.phone());
        return guardians
                .findBySchoolIdAndPhone(schoolId, phone.value())
                .map(existing -> {
                    existing.rename(details.fullName(), details.relationship());
                    if (details.smsLanguage() != null) {
                        existing.writeTo(details.smsLanguage());
                    }
                    return existing;
                })
                .orElseGet(() -> guardians.saveAndFlush(new Guardian(
                        schoolId, details.fullName(), phone, details.relationship(), details.smsLanguage())));
    }

    private void link(UUID studentId, UUID guardianId, boolean primary) {
        jdbc.sql("""
                        insert into student_guardian (student_id, guardian_id, is_primary)
                        values (:studentId, :guardianId, :primary)
                        on conflict (student_id, guardian_id) do update set is_primary = excluded.is_primary
                        """)
                .param("studentId", studentId)
                .param("guardianId", guardianId)
                .param("primary", primary)
                .update();
    }

    private void setOptionalItems(UUID schoolId, UUID studentId, List<String> codes) {
        if (codes == null) {
            return;
        }
        jdbc.sql("delete from student_optional_item where student_id = :studentId")
                .param("studentId", studentId)
                .update();
        for (String code : codes) {
            int linked = jdbc.sql("""
                            insert into student_optional_item (student_id, fee_item_id)
                            select :studentId, id from fee_item
                            where school_id = :schoolId and code = :code and optional
                            on conflict do nothing
                            """)
                    .param("studentId", studentId)
                    .param("schoolId", schoolId)
                    .param("code", code.trim().toUpperCase(Locale.ROOT))
                    .update();
            if (linked == 0 && !hasItem(schoolId, code)) {
                throw new SetupRuleException("No optional fee item with code " + code);
            }
        }
    }

    private boolean hasItem(UUID schoolId, String code) {
        return jdbc.sql("select count(*) from fee_item where school_id = :schoolId and code = :code and optional")
                        .param("schoolId", schoolId)
                        .param("code", code.trim().toUpperCase(Locale.ROOT))
                        .query(Long.class)
                        .single()
                > 0;
    }

    /**
     * @param className null to leave the student without a class
     * @param optionalItemCodes optional fee items the student takes, such as TRANSPORT; null leaves them
     *     unchanged
     */
    public record Enrolment(
            String admissionNumber,
            String fullName,
            String className,
            String stream,
            List<GuardianDetails> guardians,
            List<String> optionalItemCodes) {}

    /** @param smsLanguage {@code en} or {@code sw}; null keeps the current language, English for a new guardian */
    public record GuardianDetails(String fullName, String phone, String relationship, String smsLanguage) {
        public GuardianDetails(String fullName, String phone, String relationship) {
            this(fullName, phone, relationship, null);
        }
    }

    public record GuardianView(
            UUID id, String fullName, String phone, String relationship, String smsLanguage, boolean primary) {}
}
