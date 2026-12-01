package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyCount;
import project.study.study_project.map.domain.DocumentClear;
import project.study.study_project.map.repository.DocumentClearRepository;
import project.study.study_project.map.repository.DocumentClearRepository.Finished;
import project.study.study_project.map.repository.LineClearRepository;
import project.study.study_project.quiz.domain.Submission;
import project.study.study_project.quiz.service.StationRecorder;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 역에 불 켜기 — 편을 마친 기록, 역이 켜진 때, 노선을 다 켠 때(설계 2026-12-01-station-light). */
@Service
@RequiredArgsConstructor
public class StationLightService implements StationRecorder {

    /** 이보다 짧은 노선은 다 켜도 목도리를 주지 않는다. 역 하나짜리 노선이 있다 */
    static final int MIN_LINE_STATIONS = 5;

    private final StationCatalog stationCatalog;
    private final LearningPathStatsRepository statsRepository;
    private final DocumentClearRepository clearRepository;
    private final LineClearRepository lineClearRepository;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long userId, Submission submission) {
        if (!submission.isCorrect()) {
            return;
        }
        List<Finished> finished = clearRepository.findFinishedWithoutRecord(userId);
        if (finished.isEmpty()) {
            return;   // 대부분의 제출이 여기서 끝난다
        }
        finished.forEach(f -> clearRepository.record(userId, f.getDocumentId(), f.getClearedAt()));
        lightStations(userId, finished.stream().map(Finished::getDocumentId).collect(Collectors.toSet()));
    }

    private void lightStations(Long userId, Set<Long> finishedIds) {
        Map<Long, DocumentClear> clears = clearRepository.findAllByUserId(userId).stream()
                .filter(c -> c.getDocumentId() != null)   // 지워진 문서의 줄
                .collect(Collectors.toMap(DocumentClear::getDocumentId, Function.identity()));

        stationCatalog.load().forEach((domain, stations) -> {
            List<Station> touched = stations.stream()
                    .filter(s -> s.docs().stream().anyMatch(d -> finishedIds.contains(d.id()))).toList();
            if (touched.isEmpty()) {
                return;
            }
            Set<String> withProblems = slugsWithProblems(stations);
            touched.forEach(s -> lightIfComplete(s, withProblems, clears));
            clearLineIfComplete(userId, domain, stations, withProblems, clears);
        });
    }

    private Set<String> slugsWithProblems(List<Station> stations) {
        List<String> slugs = stations.stream().flatMap(s -> s.docs().stream()).map(Station.Doc::slug).toList();
        return statsRepository.countProblemsBySlug(slugs).stream().map(KeyCount::getKey).collect(Collectors.toSet());
    }

    private static void lightIfComplete(Station station, Set<String> withProblems, Map<Long, DocumentClear> clears) {
        List<Station.Doc> required = station.docs().stream().filter(d -> withProblems.contains(d.slug())).toList();
        if (isLit(station, clears) || !required.stream().allMatch(d -> clears.containsKey(d.id()))) {
            return;
        }
        required.stream().map(d -> clears.get(d.id())).max(Comparator.comparing(DocumentClear::getClearedAt))
                .ifPresent(DocumentClear::lightStation);
    }

    private void clearLineIfComplete(Long userId, DomainCode domain, List<Station> stations,
                                     Set<String> withProblems, Map<Long, DocumentClear> clears) {
        List<Station> open = stations.stream()
                .filter(s -> s.docs().stream().anyMatch(d -> withProblems.contains(d.slug()))).toList();
        if (open.size() < MIN_LINE_STATIONS || !open.stream().allMatch(s -> isLit(s, clears))) {
            return;
        }
        LocalDateTime last = open.stream().flatMap(s -> s.docs().stream()).map(d -> clears.get(d.id()))
                .filter(Objects::nonNull).map(DocumentClear::getStationLitAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElseThrow();
        lineClearRepository.record(userId, domain.value(), last);
    }

    private static boolean isLit(Station station, Map<Long, DocumentClear> clears) {
        return station.docs().stream().map(d -> clears.get(d.id()))
                .anyMatch(c -> c != null && c.getStationLitAt() != null);
    }
}
