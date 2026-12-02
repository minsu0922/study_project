package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository;
import project.study.study_project.learningpath.repository.LearningPathStatsRepository.KeyCount;
import project.study.study_project.map.domain.DocumentClear;
import project.study.study_project.map.domain.StationLevel;
import project.study.study_project.map.repository.DocumentClearRepository;
import project.study.study_project.map.repository.DocumentClearRepository.Finished;
import project.study.study_project.map.repository.LineClearRepository;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.ColorRow;
import project.study.study_project.quiz.domain.Submission;
import project.study.study_project.quiz.dto.StationArrival;
import project.study.study_project.quiz.service.StationRecorder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 역에 불 켜기 — 편을 마친 기록, 역이 켜진 때, 노선을 다 켠 때(설계 2026-12-01-station-light). */
@Service
@RequiredArgsConstructor
public class StationLightService implements StationRecorder {

    /** 이보다 짧은 노선은 다 켜도 목도리를 주지 않는다. 역 하나짜리 노선이 있다 */
    static final int MIN_LINE_STATIONS = 5;

    private final StationCatalog stationCatalog;
    private final DomainCatalog domainCatalog;
    private final MapQueryRepository mapRepository;
    private final LearningPathStatsRepository statsRepository;
    private final DocumentClearRepository clearRepository;
    private final LineClearRepository lineClearRepository;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StationArrival> record(Long userId, Submission submission) {
        if (!submission.isCorrect()) {
            return Optional.empty();
        }
        Long topicId = submission.getProblem().getTopicId();
        return topicId != null ? settleCode(userId, topicId) : settle(userId, submission.getProblem().getDocumentSlug());
    }

    /** 예전에 마친 편을 기록만 한다. 이 기능이 나가기 전에 푼 사람이 홈을 열 때 레벨과 노선도를 맞춘다 */
    @Transactional
    public void settle(Long userId) {
        settle(userId, null);
        settleCode(userId, null);
    }

    /**
     * 자바 코드 노선 — 문제를 다 맞힌 코드 역을 켠다. 목도리는 주지 않는다(분야 노선의 기록이라 분야 외래키가 걸려 있다).
     *
     * @param topicId 방금 푼 문제의 코드 역. 그 역이 이번에 켜졌을 때만 알린다
     */
    private Optional<StationArrival> settleCode(Long userId, Long topicId) {
        List<DocumentClearRepository.FinishedCode> finished = clearRepository.findFinishedCodeWithoutRecord(userId);
        if (finished.isEmpty()) {
            return Optional.empty();
        }
        finished.forEach(f -> clearRepository.recordCode(userId, f.getTopicId(), f.getClearedAt()));
        if (topicId == null || finished.stream().noneMatch(f -> f.getTopicId().equals(topicId))) {
            return Optional.empty();
        }
        List<Station> line = stationCatalog.loadCode();
        Optional<Station> station = line.stream().filter(s -> s.id().equals(topicId)).findFirst();
        if (station.isEmpty()) {
            return Optional.empty();   // 분야가 꺼진 코드 주제
        }
        Set<Long> withProblems = mapRepository.countProblemsByTopic(line.stream().map(Station::id).toList()).stream()
                .map(MapQueryRepository.TopicCount::getTopicId).collect(Collectors.toSet());
        Set<Long> lit = clearRepository.findAllByUserId(userId).stream().map(DocumentClear::getTopicId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        List<Station> open = line.stream().filter(s -> withProblems.contains(s.id())).toList();
        int at = open.indexOf(station.get());
        Optional<StationArrival.NextStation> next = Stream.concat(open.stream().skip(at + 1), open.stream().limit(Math.max(at, 0)))
                .filter(s -> !lit.contains(s.id())).findFirst()
                .map(s -> new StationArrival.NextStation(s.id(), s.shortName(), null));

        long litCount = clearRepository.countByUserIdAndStationLitAtIsNotNull(userId);
        StationLevel level = StationLevel.of(litCount);
        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));
        List<Integer> scarf = lineClearRepository.findAllByUserIdOrderByClearedAtAscIdAsc(userId).stream()
                .map(l -> colors.getOrDefault(l.getDomain(), 1)).toList();
        return Optional.of(new StationArrival("FULL", topicId, station.get().shortName(),
                CodeLine.CODE, CodeLine.LABEL, CodeLine.COLOR_NO, "CODE",
                (int) open.stream().filter(s -> lit.contains(s.id())).count(), open.size(),
                litCount, level.name(), level != StationLevel.of(litCount - finished.size()), level.nextAt(),
                false, scarf, next.orElse(null)));
    }

    /** @param slug 방금 푼 문제의 문서. 지난 편이 함께 기록돼도 알리는 것은 이 편뿐이다 */
    private Optional<StationArrival> settle(Long userId, String slug) {
        List<Finished> finished = clearRepository.findFinishedWithoutRecord(userId);
        if (finished.isEmpty()) {
            return Optional.empty();   // 대부분의 제출이 여기서 끝난다
        }
        finished.forEach(f -> clearRepository.record(userId, f.getDocumentId(), f.getClearedAt()));
        Set<Long> finishedIds = finished.stream().map(Finished::getDocumentId).collect(Collectors.toSet());

        Map<Long, DocumentClear> clears = clearRepository.findAllByUserId(userId).stream()
                .filter(c -> c.getDocumentId() != null)   // 지워진 문서의 줄
                .collect(Collectors.toMap(DocumentClear::getDocumentId, Function.identity()));
        Set<Long> litNow = new HashSet<>();
        Set<DomainCode> clearedNow = new HashSet<>();
        List<Line> touched = new ArrayList<>();

        stationCatalog.load().forEach((domain, stations) -> {
            List<Station> mine = stations.stream()
                    .filter(s -> s.docs().stream().anyMatch(d -> finishedIds.contains(d.id()))).toList();
            if (mine.isEmpty()) {
                return;
            }
            Line line = new Line(domain, stations, slugsWithProblems(stations), clears);
            mine.stream().filter(line::light).map(Station::id).forEach(litNow::add);
            line.clearedAt().ifPresent(at -> {
                if (!lineClearRepository.existsByUserIdAndDomain(userId, domain)) {
                    lineClearRepository.record(userId, domain.value(), at);
                    clearedNow.add(domain);
                }
            });
            touched.add(line);
        });

        return touched.stream()
                .flatMap(line -> line.stations().stream().flatMap(s -> s.docs().stream()
                        .filter(d -> d.slug().equals(slug) && finishedIds.contains(d.id()))
                        .filter(d -> litNow.contains(s.id()) || !line.isLit(s))
                        .map(d -> arrival(userId, line, s, d, litNow, clearedNow))))
                .findFirst();
    }

    private Set<String> slugsWithProblems(List<Station> stations) {
        List<String> slugs = stations.stream().flatMap(s -> s.docs().stream()).map(Station.Doc::slug).toList();
        return statsRepository.countProblemsBySlug(slugs).stream().map(KeyCount::getKey).collect(Collectors.toSet());
    }

    private StationArrival arrival(Long userId, Line line, Station station, Station.Doc doc,
                                   Set<Long> litNow, Set<DomainCode> clearedNow) {
        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));
        long lit = clearRepository.countByUserIdAndStationLitAtIsNotNull(userId);
        StationLevel level = StationLevel.of(lit);
        List<Integer> scarf = lineClearRepository.findAllByUserIdOrderByClearedAtAscIdAsc(userId).stream()
                .map(l -> colors.getOrDefault(l.getDomain(), 1)).toList();
        return new StationArrival(litNow.contains(station.id()) ? "FULL" : "HALF",
                station.id(), station.shortName(),
                line.domain().value(), domainCatalog.displayName(line.domain()), colors.getOrDefault(line.domain(), 1),
                doc.advanced() ? "ADVANCED" : "BEGINNER",
                (int) line.open().stream().filter(line::isLit).count(), line.open().size(),
                lit, level.name(), level != StationLevel.of(lit - litNow.size()), level.nextAt(),
                clearedNow.contains(line.domain()), scarf, line.nextAfter(station).orElse(null));
    }

    /** 한 노선과 내 기록. clears는 한 사용자의 것을 노선들이 함께 쓴다 */
    private record Line(DomainCode domain, List<Station> stations, Set<String> withProblems,
                        Map<Long, DocumentClear> clears) {

        boolean isLit(Station station) {
            return station.docs().stream().map(d -> clears.get(d.id()))
                    .anyMatch(c -> c != null && c.getStationLitAt() != null);
        }

        /** 켤 수 있는 역 — 문제가 있는 편이 하나라도 있다 */
        List<Station> open() {
            return stations.stream().filter(s -> !required(s).isEmpty()).toList();
        }

        private List<Station.Doc> required(Station station) {
            return station.docs().stream().filter(d -> withProblems.contains(d.slug())).toList();
        }

        /** 공개된 편을 다 마쳤으면 켠다. @return 지금 켜졌는가 */
        boolean light(Station station) {
            List<Station.Doc> required = required(station);
            if (isLit(station) || !required.stream().allMatch(d -> clears.containsKey(d.id()))) {
                return false;
            }
            Optional<DocumentClear> last = required.stream().map(d -> clears.get(d.id()))
                    .max(Comparator.comparing(DocumentClear::getClearedAt));
            last.ifPresent(DocumentClear::lightStation);
            return last.isPresent();
        }

        /** 노선을 다 켰으면 마지막 역을 켠 때 */
        Optional<LocalDateTime> clearedAt() {
            List<Station> open = open();
            if (open.size() < MIN_LINE_STATIONS || !open.stream().allMatch(this::isLit)) {
                return Optional.empty();
            }
            return open.stream().flatMap(s -> s.docs().stream()).map(d -> clears.get(d.id()))
                    .filter(Objects::nonNull).map(DocumentClear::getStationLitAt).filter(Objects::nonNull)
                    .max(Comparator.naturalOrder());
        }

        /** 노선 순서로 다음 역. 끝까지 가면 앞에서부터 다시 찾는다 */
        Optional<StationArrival.NextStation> nextAfter(Station station) {
            List<Station> open = open();
            int at = open.indexOf(station);
            return Stream.concat(open.stream().skip(at + 1), open.stream().limit(Math.max(at, 0)))
                    .filter(s -> !isLit(s)).findFirst()
                    .map(s -> new StationArrival.NextStation(s.id(), s.shortName(), readNext(s)));
        }

        private String readNext(Station station) {
            return required(station).stream()
                    .filter(d -> !clears.containsKey(d.id()))
                    .min(Comparator.comparing(Station.Doc::advanced)).map(Station.Doc::slug).orElseThrow();
        }
    }
}
