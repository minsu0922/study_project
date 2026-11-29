package project.study.study_project.map.service;

import project.study.study_project.llm.domain.TopicQueueItem;

/** 노선도 역 이름 — 관리자가 적은 짧은 이름, 없으면 줄인 주제 문장. */
final class StationNames {

    private static final int MAX = 24;
    private static final int MAX_INNER = 12;
    private static final String[] SEPARATORS = {" — ", " (", "—"};

    private StationNames() {
    }

    static String of(TopicQueueItem topic) {
        return of(topic.getShortName(), topic.getTopic());
    }

    static String of(String shortName, String topic) {
        return shortName != null ? shortName : shorten(topic);
    }

    /** 구분자(" — ", " (", "—") 중 처음 나오는 곳 앞까지 자르고, 그래도 24자를 넘으면 24자 + 줄임표 */
    static String shorten(String topic) {
        String s = topic;
        int cut = -1;
        for (String sep : SEPARATORS) {
            int i = s.indexOf(sep);
            if (i > 0 && (cut < 0 || i < cut)) {
                cut = i;
            }
        }
        if (cut > 0) {
            s = s.substring(0, cut);
        }
        s = s.strip();
        return s.length() > MAX ? s.substring(0, MAX) + "…" : s;
    }

    /** 문서 제목에서 역 이름을 딴다. 제목 끝 괄호에 든 짧은 이름(예: TIME_WAIT)이 있으면 그것을 쓴다 */
    static String ofTitle(String title) {
        int open = title.lastIndexOf('(');
        if (open > 0 && title.endsWith(")")) {
            String inner = title.substring(open + 1, title.length() - 1).strip();
            if (!inner.isEmpty() && inner.length() <= MAX_INNER) {
                return inner;
            }
        }
        return shorten(title);
    }

    /** 주제 문장에서 줄표 뒤 설명. 없으면 null */
    static String description(String topic) {
        int i = topic.indexOf('—');
        if (i < 0) {
            return null;
        }
        String rest = topic.substring(i + 1).strip();
        return rest.isEmpty() ? null : rest;
    }
}
