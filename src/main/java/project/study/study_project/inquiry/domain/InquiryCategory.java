package project.study.study_project.inquiry.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 문의의 종류. 문구는 서버가 함께 내려준다. */
@Getter
@RequiredArgsConstructor
public enum InquiryCategory {
    SCREEN("화면이 이상해요"),
    ACCOUNT("계정"),
    SUGGESTION("건의"),
    ETC("기타");

    private final String label;
}
