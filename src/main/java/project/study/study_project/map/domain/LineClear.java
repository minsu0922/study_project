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
import project.study.study_project.global.common.DomainCode;

import java.time.LocalDateTime;

/** 사용자가 역을 다 켠 노선 한 줄(V56) — 부우의 목도리 한 칸. 노선에 새 역이 생겨도 지우지 않는다. */
@Entity
@Table(name = "line_clear")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LineClear {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 30)
    private DomainCode domain;

    @Column(name = "cleared_at", nullable = false)
    private LocalDateTime clearedAt;
}
