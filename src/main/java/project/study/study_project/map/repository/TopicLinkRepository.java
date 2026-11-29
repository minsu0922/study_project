package project.study.study_project.map.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import project.study.study_project.map.domain.TopicLink;
import project.study.study_project.map.domain.TopicLinkStatus;

import java.util.List;
import java.util.Optional;

public interface TopicLinkRepository extends JpaRepository<TopicLink, Long> {

    /** 작은 번호가 a다({@link TopicLink#getTopicAId()}). */
    Optional<TopicLink> findByTopicAIdAndTopicBId(Long topicAId, Long topicBId);

    List<TopicLink> findAllByStatusOrderByTopicAIdAscTopicBIdAsc(TopicLinkStatus status);
}
