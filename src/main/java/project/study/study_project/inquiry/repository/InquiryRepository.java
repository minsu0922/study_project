package project.study.study_project.inquiry.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import project.study.study_project.inquiry.domain.Inquiry;

public interface InquiryRepository extends JpaRepository<Inquiry, Long> {

    Page<Inquiry> findByUserIdOrderByIdDesc(Long userId, Pageable pageable);

    /** 답할 것은 오래 기다린 것부터 */
    Page<Inquiry> findByAnsweredAtIsNullOrderByIdAsc(Pageable pageable);

    Page<Inquiry> findByAnsweredAtIsNotNullOrderByAnsweredAtDesc(Pageable pageable);

    long countByAnsweredAtIsNull();
}
