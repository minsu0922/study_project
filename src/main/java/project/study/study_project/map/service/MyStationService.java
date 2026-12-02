package project.study.study_project.map.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.map.domain.DocumentClear;
import project.study.study_project.map.domain.StationLevel;
import project.study.study_project.map.dto.MyStationsResponse;
import project.study.study_project.map.dto.MyStationsResponse.Stamp;
import project.study.study_project.map.repository.DocumentClearRepository;
import project.study.study_project.map.repository.LineClearRepository;
import project.study.study_project.map.repository.MapQueryRepository;
import project.study.study_project.map.repository.MapQueryRepository.ColorRow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 내가 켠 역과 레벨. 켜는 일은 {@link StationLightService}가 한다. */
@Service
@RequiredArgsConstructor
public class MyStationService {

    private final StationLightService lightService;
    private final StationCatalog stationCatalog;
    private final DomainCatalog domainCatalog;
    private final MapQueryRepository mapRepository;
    private final DocumentClearRepository clearRepository;
    private final LineClearRepository lineClearRepository;

    /** 읽기 전에 예전에 마친 편을 기록한다. 안 하면 노선도는 켜져 있는데 레벨은 0으로 보인다 */
    @Transactional
    public MyStationsResponse mine(Long userId) {
        lightService.settle(userId);
        List<DocumentClear> records = clearRepository.findAllByUserId(userId);
        Map<Long, DocumentClear> clears = records.stream().filter(c -> c.getDocumentId() != null)
                .collect(Collectors.toMap(DocumentClear::getDocumentId, Function.identity()));
        Map<Long, DocumentClear> codeClears = records.stream().filter(c -> c.getTopicId() != null)
                .collect(Collectors.toMap(DocumentClear::getTopicId, Function.identity()));
        Map<DomainCode, Integer> colors = mapRepository.lineColors().stream()
                .collect(Collectors.toMap(ColorRow::getDomain, ColorRow::getLineColor));

        List<Stamp> stamps = new ArrayList<>();
        String lastLine = null;
        DocumentClear last = null;
        for (Map.Entry<DomainCode, List<Station>> line : stationCatalog.load().entrySet()) {
            for (Station s : line.getValue()) {
                List<DocumentClear> mine = s.docs().stream().map(d -> clears.get(d.id())).filter(Objects::nonNull).toList();
                for (DocumentClear c : mine) {
                    if (last == null || c.getClearedAt().isAfter(last.getClearedAt())) {
                        last = c;
                        lastLine = line.getKey().value();
                    }
                }
                mine.stream().map(DocumentClear::getStationLitAt).filter(Objects::nonNull).min(Comparator.naturalOrder())
                        .ifPresent(at -> stamps.add(new Stamp(s.id(), s.shortName(), line.getKey().value(),
                                domainCatalog.displayName(line.getKey()), colors.getOrDefault(line.getKey(), 1), at)));
            }
        }
        for (Station s : stationCatalog.loadCode()) {
            DocumentClear c = codeClears.get(s.id());
            if (c == null) {
                continue;
            }
            if (last == null || c.getClearedAt().isAfter(last.getClearedAt())) {
                last = c;
                lastLine = CodeLine.CODE;
            }
            stamps.add(new Stamp(s.id(), s.shortName(), CodeLine.CODE, CodeLine.LABEL, CodeLine.COLOR_NO, c.getStationLitAt()));
        }
        stamps.sort(Comparator.comparing(Stamp::litAt).reversed());

        long lit = records.stream().filter(c -> c.getStationLitAt() != null).count();
        StationLevel level = StationLevel.of(lit);
        List<Integer> scarf = lineClearRepository.findAllByUserIdOrderByClearedAtAscIdAsc(userId).stream()
                .map(l -> colors.getOrDefault(l.getDomain(), 1)).toList();
        return new MyStationsResponse(lit, level.name(), level.nextAt(), scarf, lastLine, stamps);
    }
}
