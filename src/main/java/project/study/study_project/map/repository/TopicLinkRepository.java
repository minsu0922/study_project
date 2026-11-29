package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import project.study.study_project.map.domain.TopicLink;

public interface TopicLinkRepository extends JpaRepository<TopicLink, Long> {
}
