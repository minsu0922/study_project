package project.study.study_project.map.domain;

/** 불을 켠 역 수로 정하는 레벨. 저장하지 않는다 — 기록의 수로 늘 계산된다. */
public enum StationLevel {

    APPRENTICE(0), ASSISTANT(1), DRIVER(5), CHIEF(15);

    private final int requiredStations;

    StationLevel(int requiredStations) {
        this.requiredStations = requiredStations;
    }

    public static StationLevel of(long litStations) {
        StationLevel level = APPRENTICE;
        for (StationLevel candidate : values()) {
            if (litStations >= candidate.requiredStations) {
                level = candidate;
            }
        }
        return level;
    }

    /** 다음 레벨에 필요한 역 수. 마지막 레벨이면 null */
    public Integer nextAt() {
        return ordinal() + 1 < values().length ? values()[ordinal() + 1].requiredStations : null;
    }
}
