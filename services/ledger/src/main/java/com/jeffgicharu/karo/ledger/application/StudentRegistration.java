package com.jeffgicharu.karo.ledger.application;

import com.jeffgicharu.karo.ledger.domain.student.Student;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Enrols a student and opens their account in the school ledger. */
@Service
public class StudentRegistration {

    private final Students students;
    private final LedgerAccounts accounts;

    public StudentRegistration(Students students, LedgerAccounts accounts) {
        this.students = students;
        this.accounts = accounts;
    }

    @Transactional
    public Student register(UUID schoolId, String admissionNumber, String fullName, String className) {
        UUID studentId = UUID.randomUUID();
        students.insert(studentId, schoolId, admissionNumber.trim(), fullName.trim(), className);
        UUID receivable = accounts.openStudentAccount(schoolId, studentId, fullName.trim());
        return new Student(studentId, schoolId, admissionNumber.trim(), fullName.trim(), className, receivable);
    }
}
