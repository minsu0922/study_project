package project.study.study_project.map.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 사용자가 문제를 다 맞힌 편 한 줄(V56). 새 문제가 붙어도 지우지 않는다.
 * 쓰기는 {@code INSERT ... ON DUPLICATE KEY UPDATE}라(DocumentClearRepository) 생성자가 없다.
 */
@Entity
@Table(name = "document_clear")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DocumentClear {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** 문서가 지워지면 DB가 null로 돌린다. 켠 역의 수는 그대로 남는다. */
    @Column(name = "document_id")
    private Long documentId;

    /** 자바 코드 노선의 역을 켠 줄이면 그 코드 주제(V58). 이때 document_id는 비어 있고 station_lit_at이 늘 찬다 */
    @Column(name = "topic_id")
    private Long topicId;

    @Column(name = "cleared_at", nullable = false)
    private LocalDateTime clearedAt;

    /** 이 편을 마쳐 역이 켜졌으면 그때. 역 하나에 한 줄만 찍는다. */
    @Column(name = "station_lit_at")
    private LocalDateTime stationLitAt;

    public void lightStation() {
        this.stationLitAt = clearedAt;
    }
}
