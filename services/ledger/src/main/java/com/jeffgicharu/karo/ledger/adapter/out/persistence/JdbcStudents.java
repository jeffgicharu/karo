package com.jeffgicharu.karo.ledger.adapter.out.persistence;

import com.jeffgicharu.karo.ledger.application.Students;
import com.jeffgicharu.karo.ledger.domain.student.Student;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcStudents implements Students {

    private static final String SELECT_STUDENT = """
            select s.id, s.school_id, s.admission_number, s.full_name, s.class_name, a.id as receivable_account_id
            from student s
            join ledger_account a on a.student_id = s.id and a.school_id = s.school_id
            """;

    private final JdbcClient jdbc;

    JdbcStudents(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(UUID studentId, UUID schoolId, String admissionNumber, String fullName, String className) {
        jdbc.sql("""
                        insert into student (id, school_id, admission_number, full_name, class_name)
                        values (:id, :schoolId, :admissionNumber, :fullName, :className)
                        """)
                .param("id", studentId)
                .param("schoolId", schoolId)
                .param("admissionNumber", admissionNumber)
                .param("fullName", fullName)
                .param("className", className)
                .update();
    }

    @Override
    public Optional<Student> findByAdmissionKey(UUID schoolId, String admissionKey) {
        return jdbc.sql(SELECT_STUDENT + " where s.school_id = :schoolId and s.admission_key = :key")
                .param("schoolId", schoolId)
                .param("key", admissionKey)
                .query(JdbcStudents::map)
                .optional();
    }

    @Override
    public Optional<Student> findById(UUID schoolId, UUID studentId) {
        return jdbc.sql(SELECT_STUDENT + " where s.school_id = :schoolId and s.id = :id")
                .param("schoolId", schoolId)
                .param("id", studentId)
                .query(JdbcStudents::map)
                .optional();
    }

    private static Student map(ResultSet rs, int row) throws SQLException {
        return new Student(
                rs.getObject("id", UUID.class),
                rs.getObject("school_id", UUID.class),
                rs.getString("admission_number"),
                rs.getString("full_name"),
                rs.getString("class_name"),
                rs.getObject("receivable_account_id", UUID.class));
    }
}
