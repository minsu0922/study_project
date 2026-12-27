package project.study.study_project.llm.support;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring 밖(배치 CLI·파일 읽기)에서 쓰는 공용 ObjectMapper.
 *
 * <p>Jackson 2 기본값으로 만든다. Jackson 3 기본값은 일반 클래스의 칸을 알파벳순으로 써서
 * generated/ 파일 모양이 바뀌고, 기본형 칸의 null과 JSON 뒤 군더더기를 실패로 본다(SR #355).
 */
public final class JsonMappers {

    /** 모르는 필드가 있으면 실패한다. 우리가 쓰고 우리가 읽는 파일용. */
    public static final ObjectMapper STRICT = JsonMapper.builderWithJackson2Defaults().build();

    /** 모르는 필드는 건너뛴다. 형식이 앞서 바뀔 수 있는 파일(모델 응답·표본·지난 배치 결과)용. */
    public static final ObjectMapper LENIENT = JsonMapper.builderWithJackson2Defaults()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private JsonMappers() {
    }
}
