package project.study.study_project.llm.client;

import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StructuredMessageCreateParams;
import com.anthropic.models.messages.ThinkingConfigAdaptive;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import project.study.study_project.document.support.DocumentEditions;
import project.study.study_project.global.common.DomainCode;
import project.study.study_project.domainsetting.support.DefaultDomains;
import project.study.study_project.global.exception.BusinessException;
import project.study.study_project.global.exception.ErrorCode;
import project.study.study_project.domainsetting.support.DomainCatalog;
import project.study.study_project.llm.support.ConceptMaterials;
import project.study.study_project.llm.support.TopicBoxes;
import project.study.study_project.llm.support.TopicBrief;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Claude API 기반 개념 문서 생성기 — 설계 docs/15.
 *
 * <p><b>이 문서는 "읽을거리"가 아니라 "문제의 원재료"다.</b> 한 편의 문서로 3일에 걸쳐
 * 초급·중급·고급 문제를 뽑을 계획이므로, 세 층위의 재료가 문서 안에 <b>물리적으로</b> 들어 있어야 한다.
 * 그냥 "좋은 개념 문서를 써라"라고 하면 정의와 기본 동작(초급 재료)만 잔뜩 있는 문서가 나온다.
 * 시스템 프롬프트에서 가장 공들인 부분이 이 요구사항인 이유다.
 *
 * <p><b>왜 문서 구조를 지정하는가.</b> 기존 문서(V3 시드)가 이미 좋은 형식을 갖고 있다 —
 * "왜 필요한가(비유) → 본론(ASCII 다이어그램 + 왜 이렇게 설계됐나) → 면접 한 줄 요약".
 * 새로 발명하는 대신 그 형식을 따르게 했다. AI가 쓴 문서와 손으로 쓴 문서가 한 화면에
 * 섞여 나오는데 형식이 다르면 그것만으로 티가 난다.
 *
 * <p><b>1차 실물(2026-08-11 캐시 전략)을 보고 고친 것</b>: 읽기 쉬웠지만 두 가지가 아쉬웠다.
 * ① 용어가 문맥으로 짐작만 되고 정의되지 않은 채 지나가는 곳이 있었다 → [용어 다루기] 절 신설.
 * ② 정작 면접에서 <b>어떻게 물어보는지</b>가 없었다 → "## 면접에서 이렇게 물어본다" 섹션 신설.
 * 이 섹션은 학습용인 동시에 <b>2단계 문제 생성의 최상급 재료</b>다 — 질문·요점 쌍이 그대로
 * 문항의 씨앗이 된다. 두 절을 넣느라 분량 상한을 2,000자에서 3,500자로 올렸는데,
 * 실측 비용이 편당 $0.2 수준이라 늘려도 월 몇 천 원 안에서 끝난다고 판단했다.
 *
 * <h2>2026-08-14 개정 — 고급 재료가 사흘을 못 버텼다</h2>
 *
 * <p><b>증상</b>: 캐시 문서(3,660자)로 08-13에 중급 5문제는 멀쩡히 나왔는데, 08-14 고급 날에는
 * 3개만 나왔고 그중 하나가 지문이 빈 껍데기였다. 세어 보니 원인이 분명했다 — 고급 재료로 쓸
 * 항목이 문서에 8개 있었는데 앞선 이틀이 6개를 이미 먹었고, 남은 것으로는 5문제가 안 나왔다.
 * 문서 한 편으로 15문제(5개×3일)를 만든다는 건 <b>문제당 원재료 244자</b>였다.
 *
 * <p><b>고친 방향 — 총량이 아니라 고급 재료를 늘린다.</b> 분량만 균등하게 올리면 초급 재료
 * (용어 정의)가 같이 늘어 효과가 희석된다. 실측에서 지면 배분을 실제로 결정한 것은
 * <b>개수를 박은 지시</b>였다: 유일하게 숫자가 있던 "면접 질문 3~4개"가 그대로 지켜져 전체의
 * 28%를 차지했다. 반면 고급 재료는 한 줄 서술뿐이라 강제력이 없었다. 그래서
 * ① 고급 전용 절({@code ## 언제 깨지는가})을 <b>필수로 승격</b>하고(전에는 모델 재량이라
 * 아예 없는 문서가 나올 수 있었다), ② "서로 다른 항목 5가지 이상"으로 개수를 박고,
 * ③ 늘린 지면을 그 절과 면접 질문에만 쓰라고 못 박았다.
 *
 * <p><b>문제 수를 줄이지 않은 이유</b>: 5→3이면 월 45문제가 27문제가 된다. 문서를 3,500→5,500자로
 * 늘리는 값은 편당 $0.1 남짓이고 4일에 한 번인데, 문제 수를 줄이면 학습량이 직접 깎인다.
 * 그래도 고급 날이 계속 마르면 전체가 아니라 <b>고급 날만</b> 줄이는 것이 다음 수순이다.
 *
 * <p><b>구조도 함께 바꿨다(사용자 요청)</b>: 정의가 맨 앞에 오도록 {@code ## 무엇인가}를 신설했다.
 * 전에는 캐시의 정의가 비유 세 문장 뒤에 나왔고, 그마저 "왜 필요한가" 안에 묻혀 있어
 * 나중에 찾아보기 어려웠다. 같은 이유로 [덜어낼 것] 절을 신설해 예고("용어 두 개만 먼저
 * 정리한다")·연결("서버도 같다")·비유의 부연 같은 군더더기를 이름으로 금지했다.
 * <b>이 절은 분량 상한을 올리는 것과 짝이다</b> — 담백 규칙 없이 상한만 올리면 늘어난 지면이
 * 부연으로 채워진다. 프롬프트에 실물 예시를 적어 둔 것은 추상적 금지보다 훨씬 잘 지켜지기 때문이다
 * (중복 회피 목록을 "비슷한 것 금지"가 아니라 실제 제목 목록으로 주는 것과 같은 판단).
 *
 * <h2>2026-08-15 후속 — 용어 목록이 한 문단으로 붙어 나왔다</h2>
 *
 * <p>위 개정 후 첫 실물(트랜잭션 격리 수준, 5,483자)은 지시를 그대로 지켰다. 그런데 새로 만든
 * "핵심 용어 3~5개"가 화면에서 <b>한 문단으로 뭉쳐</b> 나왔다. 원인은 모델이 아니라 <b>내가 준
 * 형식</b>이었다 — "각각 한 줄로"라고만 적고 예시를 {@code **용어** — 정의.}로 줬는데,
 * 마크다운에서 홑줄바꿈은 문단을 끊지 않는다(marked 기본 {@code breaks:false}). 정의를 맨 앞에
 * 올려 찾기 쉽게 하려던 절이, 정작 가장 읽기 어려운 덩어리가 된 셈이다.
 *
 * <p>고친 방법은 예시에 하이픈 하나를 붙이는 것이다({@code - **용어** — 정의.}).
 * <b>렌더링 결과까지 확인하지 않고 형식을 지시한 것이 실수</b>였다. 프롬프트가 요구하는 형식은
 * 원문이 아니라 화면에서 어떻게 보이는지로 검증해야 한다. 검증기가 이걸 못 잡는 이유도
 * 같다 — {@code DocumentDraftValidator}는 절이 있는지·태그가 있는지처럼 <b>원문에서 판정
 * 가능한 것</b>만 본다. 렌더링 모양은 사람이 볼 수밖에 없는 영역이다.
 *
 * <h2>2026-08-15 후속 — "실무에서는 이렇게 쓴다" 절 신설</h2>
 *
 * <p><b>육하원칙을 그대로 여섯 절로 박자는 제안이 있었고, 그중 한 칸만 받았다.</b>
 * 지금 구조는 이미 네 칸을 덮는다 — 무엇을({@code ## 무엇인가}), 왜({@code ## 왜 필요한가}),
 * 어떻게(본론), 언제({@code ## 언제 깨지는가}).
 *
 * <p><b>"누가"를 넣지 않은 이유</b>: CS 개념에서 행위 주체는 답이 정해져 있다 —
 * 격리 수준은 "DBMS가", 캐시는 "애플리케이션이", XSS는 "브라우저가". 정보가 아니라 빈칸
 * 채우기가 되고, 모델은 칸을 비우지 못하니 무슨 말이든 채운다. 바로 위 {@code [덜어낼 것]}
 * 절과 정면으로 부딪친다 — 군더더기를 금지하면서 군더더기가 나올 칸을 만드는 셈이다.
 *
 * <p><b>"어디서"만 받은 이유</b>: 실제로 비어 있었다. 8/15 실물(트랜잭션 격리 수준)을 끝까지
 * 읽어도 <b>이 개념을 코드 어디에서 만나는지</b>를 알 수 없다 — 어디에 설정하는지,
 * 기본값이 무엇인지(MySQL InnoDB는 REPEATABLE READ, PostgreSQL은 READ COMMITTED),
 * 문제가 생기면 어떤 이름으로 로그에 뜨는지. 면접에서 실제로 묻는 것들이고,
 * 문제 재료로도 <b>초급·중급 쪽</b>을 늘린다(고급 재료를 깎지 않는다는 뜻이다).
 *
 * <p><b>이름을 "어디서 만나는가"에서 바꿨다(같은 날, 지시를 처음 써 보고).</b> "어디서"는
 * 위치를 묻는 말이라, 지시가 저절로 <b>설정 항목 이름·기본값·에러 메시지 카탈로그</b>로
 * 흘렀다. 정작 알고 싶은 것은 위치가 아니라 <b>이 개념을 실제로 어떻게 쓰는가</b>였다.
 * 절 이름은 모델이 되돌아갈 자리를 만든다 — 안쪽 지시만 고치고 이름을 두면 다음에
 * 프롬프트를 손볼 때 다시 카탈로그 쪽으로 끌려간다. 그래서 이름부터 바꾸고,
 * 곁가지(설정 이름·기본값)는 "장면을 설명하는 데 꼭 필요할 때만"으로 강등했다.
 *
 * <h2>2026-08-15 후속 2 — ASCII 다이어그램을 걷어냈다</h2>
 *
 * <p><b>느낌이 아니라 측정으로 확인한 결함이다.</b> 8/15 실물의 격리 수준 표를 렌더링된
 * 상태에서 재 보니, 헤더 줄의 칸 끝은 182px인데 바로 아래 데이터 줄의 같은 칸은 161px이었다.
 * <b>21px 어긋난다.</b> 원인은 폭이다 — 이 화면의 등폭 글꼴에서 한글 4글자와 영문 8칸이
 * 똑같이 56px이다. 즉 한글 한 글자가 공백 2칸이라, 모델이 글자마다 그 환산을 정확히
 * 해내야만 칸이 맞는다. 매번 해낼 리가 없다. 게다가 {@code <pre>}의 기본 글자 크기가
 * 13px이라 본문보다 작게 나와 읽기도 나쁘다.
 *
 * <p>그래서 표현 수단을 용도별로 갈랐다: <b>비교·대조는 마크다운 표</b>(브라우저가 칸을
 * 맞춰 준다 — 사람이 공백으로 맞출 일이 아니다), <b>순서 있는 흐름은 번호 목록</b>,
 * 코드블록은 진짜 코드·명령·설정에만. 그림은 "표로도 목록으로도 담기지 않는 구조"에만
 * 남겼다 — 전면 금지도 검토했지만 메모리 배치나 네트워크 계층처럼 그림이 정말 필요한
 * 주제에서 표현 수단이 통째로 사라진다.
 *
 * <p>같은 자리에서 {@code **왜 이렇게 설계됐는가**}를 {@code ### }로 올렸다. 굵은 글씨
 * 한 줄은 마크다운에서 그냥 문단이라 크기도 간격도 본문과 같다 — 소제목처럼 <b>보이라고</b>
 * 굵게 쓴 것이 정작 위계를 못 만들었다. 덧붙여 "설계 판단이 있는 섹션에만" 붙이도록 했다.
 * 8/15 실물은 세 섹션 모두에 붙어 있었는데, 매번 나오면 의례가 되어 눈이 그냥 지나친다.
 *
 * <p><b>표를 쓰라고 시키려면 표가 제대로 보여야 한다</b>는 점도 같이 처리했다 —
 * {@code style.css}의 {@code .doc-body}에 표 스타일이 아예 없어서 테두리 없는 맨 표로
 * 나왔다. 프롬프트만 고치고 끝냈으면 ASCII보다 나을 것이 없었다.
 *
 * <p><b>분량 상한을 5,500 → 5,800으로 함께 올렸다.</b> 절만 늘리고 상한을 그대로 두면
 * 모델이 300자를 어디선가 빼야 하는데, 위 {@code [분량]}이 "늘어난 지면은 언제 깨지는가와
 * 면접 질문에 쓰라"고만 말할 뿐 <b>줄일 때 어디를 줄이라</b>는 말이 없었다. 8/15 실물이
 * 5,483자로 상한에 17자 붙어 나온 터라 여유가 없다 — 8/14에 겨우 늘려 놓은 고급 재료가
 * 다시 깎이면 원점이다. 그래서 새 절의 몫을 따로 얹고, "줄여야 하면 도입·부연부터"라는
 * 한 줄을 함께 넣었다. {@code DocumentDraftValidator.WARN_LENGTH}도 같은 값으로 올린다 —
 * 짝을 안 맞추면 지시대로 쓴 문서가 매번 경고를 달고 나온다(그 이유는 그 상수 주석 참고).
 *
 * <h2>2026-08-15 후속 3 — 프롬프트 전체를 다시 씀(사용자 작성)</h2>
 *
 * <p>사용자가 프롬프트를 통째로 다시 써 왔고, 그대로 반영하면서 네 곳만 손봤다.
 * 무엇을 고쳤는지보다 <b>왜 그 넷이었는지</b>가 남길 가치가 있다.
 *
 * <ol>
 *   <li><b>{@code [주제] {개념명}} 블록을 뺐다.</b> 주제·중복 회피 목록·태그는 요청마다 바뀌므로
 *       {@link #buildPrompt}가 만드는 user 메시지의 몫이다. 시스템 쪽에 두면 치환되지 않은
 *       자리표시자가 매 요청에 그대로 실리고, 시스템/유저를 나눈 이유인 프롬프트 캐시도
 *       흐려진다. 한 덩어리로 다시 쓸 때 가장 빠지기 쉬운 함정이라 테스트로 막아 뒀다.
 *   <li><b>분량 6,000자에 맞춰 {@code WARN_LENGTH}를 같이 올렸다.</b> 이 짝을 놓치는 사고가
 *       세 번째라, 이번에는 두 값을 <b>테스트로 묶었다</b>
 *       ({@code lengthInstructionMatchesValidatorWarnLine}). 사람 기억에 맡기는 것을 그만둔다.
 *   <li><b>"근거 자체를 빼지 마라"를 덧붙였다.</b> {@code ### 왜 이렇게 설계됐는가}를 문서 전체
 *       1개로 제한한 것은 가독성 결정으로 옳다(8/15 실물은 세 섹션 모두에 달려 의례가 됐다).
 *       다만 그 블록은 {@code [난이도 재료]}가 정의한 <b>중급 재료 그 자체</b>이기도 하다.
 *       제목만 줄일 생각이었는데 근거까지 줄면 중급 날 재료가 마른다 — 8/14에 고급 날이
 *       빈손으로 끝난 것과 똑같은 구조다. 그래서 "나머지는 본문 문장으로 녹여 쓴다"를 붙였다.
 *   <li><b>이유 두 줄을 되살렸다</b>(하이픈 목록, HTML 태그 금지). 새 프롬프트가 전반적으로
 *       군더더기를 걷어냈는데, 그 과정에서 <b>규칙이 존재하는 이유</b>도 함께 지워졌다.
 *       이 프롬프트의 오랜 원칙은 "이유를 아는 규칙이 더 잘 지켜진다"이고, 하필 이 둘은
 *       오늘 실제로 사고가 났거나(용어가 한 문단으로 뭉침) 위반 시 승인이 막히는(HTML 태그)
 *       항목이다.
 * </ol>
 *
 * <p><b>사용자가 새로 넣은 것 중 그대로 둔 것</b>: 섹션 제목의 무색무취 금지("동작 원리",
 * "구조"), "4개 이하면 실패다", 그리고 <b>제품별 설정 기본값 금지</b>. 마지막 것은 하루 전
 * 내가 "MySQL InnoDB는 REPEATABLE READ" 같은 값을 넣자고 한 것을 뒤집는 규칙인데,
 * 뒤집는 쪽이 옳다 — 기존 금지("특정 버전에서만 참인 서술")와 같은 종류이고, 기본값은
 * 모델이 가장 자신 있게 틀리는 항목이다. 면접에서 묻는 값이라 아깝지만, 틀린 값을 외우는
 * 손해가 더 크다.
 *
 * <p><b>환각 억제를 "틀리지 마라"로 쓰지 않은 이유</b>: 문서는 문제보다 길고 단정적이라
 * 검수자가 틀린 곳을 놓치기 쉽다. 그래서 금지 항목에 <b>왜 위험한지</b>를 함께 적었다 —
 * 모델은 이유를 아는 규칙을 훨씬 잘 지킨다(문제 생성 프롬프트에서 확인한 효과).
 *
 * <h2>2026-08-18 개정 — 어려운 용어가 뒤쪽 절에서 그대로 새어 나갔다</h2>
 *
 * <p><b>증상(사용자 지적)</b>: 8/15 실물(트랜잭션 격리 수준)로 만든 8/18 고급 문제가 읽히지
 * 않았다. 세어 보니 문서가 정의한 용어는 {@code ## 무엇인가}의 5개뿐이고, 뒤쪽 절에서 처음
 * 나온 <b>낙관적 잠금·비관적 잠금·공유 락·배타 락·갭 락·스냅샷 격리·
 * {@code SELECT ... FOR UPDATE}·언두 영역·백오프</b>는 정의 없이 지나갔다. 게다가 설명이
 * 전부 "스냅샷"으로 돌아가는데, 그 말 자체가 초보자에게는 그림이 그려지지 않는다.
 *
 * <p><b>규칙이 없어서가 아니었다.</b> [용어 다루기]에는 이미 "정의 없이 지나가는 용어가
 * 하나도 없어야 한다"가 있었다. 안 지켜진 이유는 <b>같은 프롬프트의 다른 규칙 셋이 그 규칙을
 * 눌렀기</b> 때문이다.
 *
 * <ol>
 *   <li><b>지면이 없었다.</b> 상한 6,000자에 5,483자로 나왔다. 정의 한 줄을 넣으려면 무언가를
 *       빼야 하는데, [분량]은 "줄이려면 도입·부연부터"라고만 말할 뿐 용어 정의를 보호 목록에
 *       넣지 않았다. → 6,800자로 올리고 용어 정의를 보호 목록에 넣었다.
 *   <li><b>형식이 정의 넣을 자리를 막았다.</b> {@code ## 언제 깨지는가}는 "각각 세 줄"로 못
 *       박혀 있는데, 하필 그 절이 <b>가장 어려운 용어가 처음 나오는 곳</b>이다. 세 칸이
 *       "언제·왜·어떻게"로 이미 차 있으니 정의를 넣을 칸이 물리적으로 없었다.
 *       → 새 용어가 나오는 항목만 네 줄을 허용했다.
 *   <li><b>비유를 한 개로 묶어 뒀다.</b> "비유는 문서 전체에서 왜 필요한가 절에서만"이라
 *       후반부에는 추상어만 남는다. 8/15 실물이 스냅샷 하나로 다섯 절을 설명한 이유이고,
 *       사용자가 "스냅샷으로만 설명한다"고 지적한 지점이 정확히 여기다.
 *       → 눈에 보이지 않는 동작을 다루는 본론 절에 하나를 더 허용했다(문서 전체 2개).
 * </ol>
 *
 * <p><b>이번의 교훈은 "규칙을 더 세게 적어도 소용없다"는 것이다.</b> "하나도 없어야 한다"보다
 * 강한 문장은 쓸 수가 없다. 지켜지지 않은 원인이 의지가 아니라 <b>지면과 형식</b>이었으므로,
 * 고친 것도 문구가 아니라 지면과 형식이다. 같은 판단으로 {@code ### 용어 한눈에} 표를 본론
 * 끝에 필수로 넣었다 — <b>둘 데가 있어야 지킨다</b>. 뒤쪽 절에서 꺼낼 용어를 미리 올려 두는
 * 자리이고, 표를 고른 이유는 분량 대비 밀도가 가장 높아서다(8/15에 비교·대조를 전부 표로
 * 옮긴 것과 같은 이유).
 *
 * <p><b>그리고 이번에는 검증기에 넘겼다.</b> 프롬프트만 고치면 다음에 또 조용히 새어 나간다 —
 * 8/15의 하이픈 사고와 같은 구조다. {@code DocumentDraftValidator}가 표 소제목의 존재와
 * 잠금 계열 용어·대문자 SQL 구문의 정의 줄을 센다. 모든 용어를 잡지는 못하고 그럴 수도 없다.
 * 넓게 잡으면 오탐이 경고 전체를 무력하게 만들기 때문에, <b>실제로 새어 나간 계열만</b> 본다.
 *
 * <h2>2026-08-18 후속 — 새 절 둘에 완성 예시를 붙였다</h2>
 *
 * <p>위 개정으로 다시 뽑은 문서(6,556자)는 지시를 대체로 지켰지만 <b>{@code ## 언제 깨지는가}의
 * 항목 형식이 흔들렸다</b> — 전에는 {@code **1. 쓰기 스큐**}였는데 이번엔 번호가 사라져
 * {@code **쓰기 스큐**}로 왔다. 검증기가 항목을 1개로 세고 "5개 이상" 경고를 띄웠는데
 * 실제로는 7개였다. 검증기 쪽 패턴은 고쳤지만({@code FAILURE_MODE_ITEM}) 원인은 그쪽이 아니다.
 * <b>프롬프트가 이 절의 형식을 한 번도 보여 준 적이 없다</b> — "각각 이름을 붙이고 세 줄로"라는
 * 서술만 있었다. 형식을 말로만 적으면 매번 다른 모양으로 온다.
 *
 * <p>그래서 항목 한 개를 통째로 예시로 넣었다. 이 저장소는 <b>예시가 규칙을 이긴다</b>는 것을
 * 반대 방향으로 이미 겪었다 — 8/15에 "하이픈 목록으로"라는 규칙이 두 번 적혀 있었는데도
 * 바로 아래 예시에 하이픈이 없자 모델은 예시를 따랐다. 그렇다면 예시 쪽에 투자하는 것이 맞다
 * (문제 생성기가 {@code difficultyExample}에서 먼저 내린 결론과 같다).
 * 예시 하나가 세 가지를 동시에 고정한다: 제목 형식, 세 줄의 역할 분담, 그리고 새 용어가
 * 나왔을 때 붙이는 네 번째 줄. {@code ### 용어 한눈에}의 표에도 같은 이유로 행 하나를 넣었다 —
 * 칸 이름만 주면 "언제 쓰나" 칸이 흔들린다.
 *
 * <p><b>예시 주제를 캐시로 고정한 이유</b>: 문서가 실제로 다룰 주제와 겹치면 형식이 아니라
 * <b>내용을 베낀다</b>. 캐시는 이 프롬프트가 이미 용어 예시({@code 캐시 미스})로 쓰던 주제라
 * "이건 예시일 뿐"이라는 신호가 뚜렷하다. 같은 이유로 문제 생성기가 쓰는 문구
 * ("형식만 참고하라. 주제는 가져다 쓰지 마라")를 그대로 붙였다.
 *
 * <p><b>완성된 문서 한 편을 통째로 주는 안은 버렸다.</b> 구조·문체·밀도를 한 번에 전달하는
 * 가장 강한 방법이지만, 4일마다 8개 분야를 도는 파이프라인에서는 모든 문서의 실무 장면이
 * 예시와 같아지고 깨지는 조건도 예시와 같은 개수로 굳는다. 게다가 <b>지금 줄 만한 완벽한
 * 실물이 없다</b> — 8/18 재생성분에도 멱등·아웃박스가 정의 없이 남아 있어서, 통째로 박으면
 * 그 결함까지 매번 복제된다. 절 단위 예시는 그 위험 없이 형식만 가져간다.
 *
 * <h2>2026-08-19 개정 — 주제가 분야만큼 넓게 나왔다</h2>
 *
 * <p><b>증상(사용자 지적)</b>: 분야만 던지니 "분야 이름에 가장 가까운 가장 큰 주제"가 돌아왔다.
 * 그러면 6,800자를 개괄에 다 쓰고 {@code ## 언제 깨지는가}가 얕아진다 — 8/14에 고급 날이
 * 빈손으로 끝난 것과 같은 구조이고, 원인만 다르다(그때는 재료 소진, 이번엔 애초에 얕음).
 *
 * <p>고친 것은 두 겹이다. <b>프롬프트</b>에는 주제의 <b>크기</b>를 지시했다 — 규칙 문장이
 * 아니라 (X)/(O) 예시로 준 이유는 이 저장소가 이미 "예시가 규칙을 이긴다"를 두 번 확인했기
 * 때문이다. <b>배치 쪽</b>에는 사람이 세부 주제를 미리 적어 두는 대기열을 뒀다
 * ({@code TopicQueue}) — 모델에게 잘 고르라고 부탁하는 것보다, 공부하고 싶은 주제를 직접
 * 적어 주는 쪽이 확실하다. 대기열이 비면 위 프롬프트 지시가 받아 준다.
 *
 * <h2>2026-08-23 개정 — 좁힌 주제가 기본 개념을 통째로 건너뛰었다</h2>
 *
 * <p><b>증상(사용자 지적)</b>: 8/23 실물 「연결이 안 될 때 어느 계층에서 끊겼는가」(6,320자)는
 * OSI 7계층을 {@code ## 무엇인가}의 용어 목록 한 줄로만 처리하고 곧바로 진단 절차로 들어갔다.
 * 각 층이 무슨 일을 하는지, 왜 일곱으로 나눴는지는 문서 어디에도 없다. 비개발자가 읽으면
 * 첫 문단에서 막힌다.
 *
 * <p><b>이건 결함이 아니라 바로 위 8/19 개정이 의도대로 작동한 결과다.</b> "분야 이름만큼 넓은
 * 주제 금지, 한 편으로 파고들 크기로 좁혀라"를 박았으니 주제가 "OSI 7계층"이 아니라 "증상으로
 * 계층 가려내기"가 된 것이 맞다. 그래서 <b>기본 개념 절을 그냥 추가하면 두 지시가 서로 싸운다</b> —
 * 좁히라는 지시와 넓게 설명하라는 지시가 같은 절을 두고 겨루면 매번 다른 쪽이 이긴다.
 *
 * <p>가른 방법은 <b>자리를 나누는 것</b>이다. 좁은 주제는 그대로 두되, 그 주제가 딛고 선
 * <b>상위 개념</b>을 설명하는 절({@code ## 바탕이 되는 개념})을 문서 맨 앞에 따로 뒀다.
 * 두 절은 다루는 대상이 달라서(상위 개념 vs 이 문서의 주제) 겹칠 일이 없고,
 * {@code ## 무엇인가}가 여전히 "이 문서가 무엇을 다루는가"의 단일 출처로 남는다.
 * 8/14에 "정의를 맨 앞에" 두기로 한 결정을 뒤집지 않는다는 뜻이다.
 *
 * <h2>같은 날 — 블로그에 그대로 올릴 수 있는 밀도로 올렸다</h2>
 *
 * <p>사용자가 목표 품질로 실제 기술 블로그 글 한 편을 제시했다(약 4,500~5,000자, 핵심 요약
 * 불릿으로 시작, Java 예제 7개, 비교표, "정리"로 마무리). 대조해 보니 <b>분량과 설명 밀도는
 * 이미 넘어서 있었고</b> 진짜 격차는 셋이었다 — 도입 요약이 없다, 코드 예제가 금지돼 있다,
 * 그림을 못 만든다.
 *
 * <ol>
 *   <li><b>{@code ## 핵심 요약} 신설.</b> [덜어낼 것]의 되풀이 금지와 정면으로 부딪치는 절이라,
 *       프롬프트에 <b>예외라고 명시</b>했다. 적어 두지 않으면 모델이 담백 규칙을 따라 이 절을
 *       비우거나 한 줄로 줄인다 — 규칙끼리 부딪칠 때 어느 쪽이 이기는지 적어 주지 않으면
 *       매번 다른 쪽이 이긴다는 것이 바로 위 문단과 같은 교훈이다.
 *   <li><b>코드 예제 허용.</b> 전에는 "긴 예제는 쓰지 마라 — 이것은 개념 문서지 튜토리얼이
 *       아니다"였다. 2~4개로 <b>개수를 박아</b> 풀었다. 무제한으로 풀지 않은 이유는 코드가
 *       늘면 문서가 튜토리얼로 미끄러지고, 무엇보다 <b>모델이 가장 자신 있게 틀리는 자리</b>가
 *       API 시그니처여서다([금지]의 제품별 기본값 금지와 같은 계열). 그래서 "표준 라이브러리와
 *       표준 SQL로 충분하다"를 함께 박았다.
 *   <li><b>그림은 포기했다.</b> 모델이 이미지를 못 만들고, ASCII는 8/15에 측정으로 걷어냈다
 *       (한글 4글자와 영문 8칸이 같은 폭이라 칸이 21px 어긋났다). 표와 번호 목록으로 대신한다.
 *   <li><b>문체는 그대로 뒀다.</b> 존댓말·이모지로 바꾸면 사이트 화면과 문제 지문의 톤까지
 *       같이 흔들린다. 평서체 "~다"도 기술 블로그에서 흔한 톤이라 그대로 올려도 어색하지 않다.
 * </ol>
 *
 * <p><b>문서 → 블로그 변환 단계를 따로 두는 안은 버렸다.</b> 사람이 검수해 통과시킨 문서를
 * 모델에 한 번 더 태우면 <b>검수를 통과한 뒤에 새 환각이 들어간다</b>. 검수 이후에는 어떤
 * 자동 변형도 두지 않는 것이 이 파이프라인의 원칙이다.
 *
 * <h2>같은 날 — 늘린 지면마다 갈 곳을 지정했다</h2>
 *
 * <p>분량을 6,800 → 12,000자로 올렸다. <b>상한만 올리면 늘어난 5,200자는 부연으로 찬다</b>는
 * 것을 이 프롬프트는 이미 두 번 확인했다(8/14, 8/15). 실제로 지면 배분을 결정한 것은 언제나
 * <b>개수를 박은 지시</b>였으므로, 이번에도 늘린 만큼을 개수로 나눠 배정했다.
 *
 * <table border="1">
 *   <caption>늘린 지면의 배정</caption>
 *   <tr><th>자리</th><th>전</th><th>후</th><th>대략</th></tr>
 *   <tr><td>{@code ## 바탕이 되는 개념}</td><td>없음</td><td>1,500~2,500자</td><td>+2,000</td></tr>
 *   <tr><td>{@code ## 핵심 요약}</td><td>없음</td><td>4~6줄</td><td>+300</td></tr>
 *   <tr><td>코드 예제</td><td>금지</td><td>2~4개</td><td>+800</td></tr>
 *   <tr><td>{@code ## 언제 깨지는가}</td><td>5가지</td><td>7가지</td><td>+700</td></tr>
 *   <tr><td>면접 질문</td><td>4~5개</td><td>6~8개</td><td>+700</td></tr>
 *   <tr><td>{@code ### 용어 한눈에}</td><td>5행</td><td>10행</td><td>+400</td></tr>
 * </table>
 *
 * <p>합이 대략 4,900자라 12,000자를 상한으로 잡았다. 하한도 9,000자로 함께 올렸다 —
 * 하한이 없으면 개수만 채우고 각 항목을 한 줄로 끝내는 문서가 나온다.
 * {@code DocumentDraftValidator.WARN_LENGTH}·{@code MAX_LENGTH}도 같은 비율로 올린다
 * (이 짝을 놓치는 사고가 세 번 나서 테스트로 묶어 뒀다).
 *
 * <h2>2026-09-03 개정 — 한 편을 입문편·심화편 두 편으로 갈랐다</h2>
 *
 * <p><b>증상(사용자 지적)</b>: 09-03 실물(스레드의 개인 공간과 공유 공간, 12,363자)을 읽고
 * "무슨 주제인지 명확하지 않고, 용어가 너무 많고, 내용 자체가 어렵다"는 판단이 나왔다.
 * 세어 보니 진단이 정확했다 — 레지스터가 12번, 시그널이 13번 나오는데 <b>둘 다 정의가 없고</b>,
 * 페이지 테이블·가상 주소·코어·시스템 호출·umask·BSS·TLB도 없었다.
 * 「언제 깨지는가」 11개 중 다섯({@code fork} 교착·시그널 처리·파일 디스크립터 재사용·
 * 작업 디렉터리·거짓 공유)은 자바 런타임에서 만날 일이 없는 C 영역이었다.
 *
 * <p><b>원인은 이 프롬프트의 요구가 전부 하한이라는 데 있었다.</b>
 * 「용어 한눈에」의 "10행 이상, 앞에서 이미 정의한 용어로 채우지 마라"는 <b>새 용어 10개를
 * 강제</b>하고, 「언제 깨지는가」의 "7가지 이상, 6개 이하면 실패다"는 실패 모드 7개를 강제하며,
 * 그 하나하나가 다시 새 용어를 끌고 온다. 반대편의 "중학생도 따라올 수 있게"에는 숫자가 없다.
 * 이 저장소가 세 번 확인한 대로 <b>숫자가 박힌 쪽이 이긴다</b>.
 *
 * <p><b>고른 해법은 자리를 나누는 것이다.</b> 문구를 세게 적는 것으로는 안 된다는 것을
 * 2026-08-18에 확인했고("하나도 없어야 한다"보다 강한 문장은 쓸 수 없다), 같은 절을 두고
 * "쉽게 써라"와 "재료를 채워라"가 겨루면 매번 다른 쪽이 이긴다는 것도 8/23에 확인했다
 * (좁히기 vs 기본 개념 — 그때 통한 처방이 {@code ## 바탕이 되는 개념}이라는 <b>별도의 자리</b>였다).
 * 이번에는 그 처방을 문서 단위로 키운다.
 *
 * <table border="1">
 *   <caption>두 편의 분담</caption>
 *   <tr><th></th><th>입문편</th><th>심화편</th></tr>
 *   <tr><td>독자</td><td>이 주제를 오늘 처음 보는 사람</td><td>입문편을 읽고 온 사람</td></tr>
 *   <tr><td>절</td><td>핵심 요약·바탕이 되는 개념·무엇인가·왜 필요한가·본론·용어 한눈에·실무에서는·자주 하는 오해·한 줄로 정리하면</td>
 *       <td>핵심 요약·이 글을 읽기 전에·용어 한눈에·실무에서 어디에 나타나는가·본론·어떤 때 통하지 않는가·면접에서 이렇게 물어본다·면접 한 줄 요약</td></tr>
 *   <tr><td>분량</td><td>11,000~14,000자</td><td>7,000~11,000자</td></tr>
 *   <tr><td>새 용어</td><td><b>6개 상한</b></td><td>8개 상한</td></tr>
 *   <tr><td>「용어 한눈에」</td><td>본론 뒤 — 이미 푼 용어의 <b>복습표</b></td>
 *       <td>글 앞머리 — 이 편의 새 용어를 <b>먼저 푸는 표</b></td></tr>
 *   <tr><td>출제</td><td>초급(1일차)·중급(2일차)</td><td>고급(3일차)</td></tr>
 * </table>
 *
 * <p><b>분할선을 여기로 그은 것은 우연이 아니다.</b>
 * {@code ClaudeProblemGenerator.SOURCE_SECTIONS}가 난이도별로 지목하는 절이 이 선과 정확히
 * 일치한다 — 초급은 {@code ## 바탕이 되는 개념}·{@code ## 무엇인가}, 중급은
 * {@code ### 왜 이렇게 설계됐는가}·{@code ## 실무에서는 이렇게 쓴다}(전부 입문편),
 * 고급은 {@code ## 언제 깨지는가}·{@code ## 면접에서 이렇게 물어본다}(전부 심화편).
 * <b>그 상수는 한 줄도 고치지 않는다.</b> 절 이름을 하나라도 옮겼다면 8/15에 겪은
 * "없는 절을 지목하는 프롬프트" 사고가 되풀이됐을 것이다.
 *
 * <p><b>심화편에 입문편 전문을 넘기는 것이 이 개정의 핵심이다.</b> 두 편을 따로 뽑으면
 * 심화편이 같은 설명을 되풀이하거나(지면 낭비) 입문편이 이미 푼 용어를 또 푼다.
 * 전문을 넘기면 "여기서 푼 용어는 다시 풀지 마라, 여기 없는 용어는 반드시 풀어라"를
 * <b>실제로 판정 가능한 지시</b>로 만들 수 있다. 지금까지 「용어 한눈에」가 새 용어 10개를
 * 강제해 메우던 자리를 이것이 대신한다.
 *
 * <p><b>입문편에서 면접 질문 절을 뺐다.</b> 초급자에게 필요한 것은 이해지 예상 문제가 아니고,
 * 무엇보다 {@code ## 면접에서 이렇게 물어본다}가 두 편에 모두 있으면 고급 재료 판정
 * ({@code DraftGeneratorCli.hasMaterialFor})이 입문편에서도 통과해 버린다.
 * <b>절 이름은 두 편에서 겹치지 않아야 한다</b> — 겹치는 순간 "어느 편을 근거로 썼는가"가
 * 로그로도 구별되지 않는다.
 *
 * <p><b>분량을 합쳐서 늘린 이유</b>(12,000 → 최대 24,000자). 나누기만 하고 총량을 유지하면
 * 두 편 다 얇아진다. 사용자가 상한 인상을 허락했으므로 늘린 지면에 갈 곳을 지정했다 —
 * 입문편은 {@code ## 바탕이 되는 개념}(1,500~2,500 → 2,500~3,500)과 코드 예제(2~4 → 3~5개),
 * 심화편은 「언제 깨지는가」 항목당 서술의 깊이다. 상한만 올리면 부연으로 찬다는 것을
 * 두 번 겪었으므로 이번에도 개수로 배정했다.
 *
 * <h2>2026-09-17 개정 — 제목을 의문문에서 명사구로 뒤집었다</h2>
 *
 * <p><b>계기</b>: 사용자가 Flyway 문서의 제목을 손으로 고쳤다. 「데이터베이스가 지금 어느
 * 단계까지 바뀌어 있는지를 무엇으로 아는가」 → 「데이터베이스 마이그레이션 도구의 버전 관리
 * 기법 (Flyway)」. 옛 제목이 <b>규칙을 어긴 결과가 아니라 규칙대로 나온 결과</b>라는 것이
 * 이 개정의 출발점이다 — {@code [제목]} 절이 "이 글이 답하는 질문 하나에 대응해야 한다"고
 * 시키고 (O) 예시까지 의문문이었다.
 *
 * <p><b>왜 명사구가 맞는가.</b> 이 문서들은 기술 블로그에 그대로 올리는 것이 목표인데(8/23
 * 개정), 목록에서 제목만 훑는 독자에게 의문문은 <b>무엇을 다루는 글인지를 끝까지 읽어야</b>
 * 알려 준다. 「…무엇으로 아는가」는 열여덟 글자를 읽고 나서야 마이그레이션 이야기라는 것을
 * 알 수 있다. 명사구는 앞 두세 낱말에서 끝난다. 제품 이름을 괄호로 뒤에 붙이는 것도 같은
 * 이유다 — 검색은 제품 이름으로 하는데, 일반 개념을 앞에 둬야 목록이 개념 순으로 읽힌다.
 *
 * <p><b>(X) 예시를 지우지 않고 옛 (O)를 (X) 자리로 내렸다.</b> 이 저장소는 "예시가 규칙을
 * 이긴다"를 세 번 확인했다. 그렇다면 뒤집을 때도 예시로 뒤집어야 한다 — 규칙 문장만 바꾸고
 * 예시를 지우면 모델은 <b>기억하는 형식</b>인 의문문으로 돌아간다. 옛 모범을 금지 예시로
 * 남겨 두는 편이 "이 형식이 아니다"를 가장 분명하게 말한다.
 *
 * <p><b>주제 문장과 제목의 말투를 갈랐다.</b> 대기열의 주제는 「Flyway — 코드는 깃으로
 * 맞추는데, 데이터베이스 구조는 무엇으로 맞추나」처럼 말하듯 적혀 있고, 그건 그대로 둔다
 * ({@code TopicQueue} 주석: 주제 문자열이 글의 각도를 정한다). 대신 "그 말투를 제목으로
 * 옮기지 마라"를 프롬프트에 박았다. 이 한 줄이 없으면 모델은 주제 문장을 <b>제목의 초안</b>으로
 * 읽는다 — 실제로 옛 제목들이 주제 문장과 거의 같은 모양이었다.
 *
 * <p><b>그리고 검증기에 넘겼다</b>({@code DocumentDraftValidator.checkTitleStyle}).
 * 프롬프트만 고치면 다음에 또 조용히 새어 나간다는 것을 8/15 하이픈 사고에서 겪었다.
 * 경고 등급인 이유는 {@code checkTitleMatchesHeading}과 같다 — 제목은 승인 뒤 수정 화면에서
 * 한 줄 고치면 되는 것이라, 문서를 다시 뽑게 만들 값이 아니다.
 */
@Slf4j
@Component
public class ClaudeDocumentGenerator implements DocumentGenerator {

    /**
     * 문서는 문제보다 길고, 사고(thinking) 토큰도 이 상한을 함께 쓴다.
     * 문제 생성(16000)보다 넉넉히 잡은 이유: 넘치면 문서가 <b>중간에 잘려</b> 통째로 버려진다.
     * 비스트리밍 요청이라 SDK 타임아웃이 걱정될 수 있지만, Java SDK는 비스트리밍 응답 대기를
     * 최대 10분까지 늘려 잡고 실측 생성 시간은 1~2분 수준이라 여유가 있다.
     * (그래도 타임아웃이 보이면 스트리밍으로 바꿔야 한다 — 그때의 신호는 AnthropicIoException이다)
     *
     * <p><b>24000 → 32000으로 올린 이유</b>: 분량 지시를 2,000자에서 3,500자로 올렸다.
     * 상한은 "여기까지 쓸 수 있다"는 한도일 뿐 실제 사용량만 과금되므로, 넉넉히 두는 쪽이
     * 잘림 사고를 막는 값싼 보험이다. 잘린 문서는 요금은 다 내고 결과는 0인 최악의 경우다.
     *
     * <p>2026-08-14에 분량을 5,500자까지 올렸지만 이 값은 그대로 둔다 — 5,500자면 사고 토큰까지
     * 합쳐도 한참 남는다. 반대로 이 값을 분량에 딱 맞게 조이면, 모델이 평소보다 길게 생각한 날
     * 문서가 잘려 그날 치가 통째로 날아간다. 여유는 여기서 두는 것이 맞다.
     *
     * <p><b>2026-08-23에 32,000 → 64,000으로 올렸다.</b> 이번에는 여유가 아니라 계산이다.
     * 분량 상한이 12,000자가 됐는데 <b>한국어는 토큰 효율이 나쁘다</b> — 글자당 대략 1.5토큰이라
     * 본문만 18,000토큰쯤 나온다. 32,000이면 사고(thinking)에 14,000이 남는데, 이 요청은
     * "무엇을 넣고 무엇을 뺄지"를 계속 저울질하는 작업이라 사고가 길어지는 날이 있다.
     * 그날 문서가 중간에 잘리면 <b>요금은 다 내고 결과는 0</b>이고, 4일에 한 번인 주기라
     * 그 손실을 다음 날 메울 수도 없다. 상한은 한도일 뿐 실제 사용량만 과금되므로 배로 둔다.
     */
    private static final long MAX_TOKENS = 64_000L;

    /**
     * 입문편에 반드시 있어야 하는 섹션 제목 — {@link #BEGINNER_SYSTEM_PROMPT}의 [문서 구조]와 짝이다.
     *
     * <p><b>왜 상수로 빼 두는가.</b> 흡수·검수 단계(1단계-B)의 {@code DocumentDraftValidator}가
     * "이 섹션이 없으면 승인 불가"를 판정하는 데 같은 목록을 쓴다. 프롬프트의 제목과 검증기의
     * 제목이 <b>따로 놀면</b> 멀쩡한 문서가 전부 막히거나(제목만 바꿨을 때) 빈껍데기가 통과한다.
     * 둘 다 조용히 일어나는 사고라 한 곳에 적어 두고 테스트로 묶었다({@code ClaudeDocumentGeneratorTest}).
     *
     * <p>{@code public}인 이유는 그 검증기가 다른 패키지({@code llm.support})에 있어서다.
     * 생성기와 검증기를 같은 패키지에 두는 대안도 있었지만, "쓰는 쪽(client)"과
     * "받아들이는 쪽(support)"은 호출 방향이 반대라 섞으면 의존 관계가 흐려진다.
     *
     * <p><b>2026-08-23에 두 개를 앞쪽에 더했다.</b> 목록의 순서가 곧 문서의 순서다 —
     * {@code ## 바탕이 되는 개념}이 {@code ## 무엇인가}보다 앞에 있는 것이 이번 개정의 핵심이라
     * 자리를 지켜 적는다. 검증기는 존재만 보고 순서는 보지 않지만, 사람이 이 목록을 읽고
     * 문서 구조를 짐작하기 때문에 어긋나 있으면 다음에 고치는 사람이 헷갈린다.
     *
     * <p><b>2026-09-03 후속: {@code ## 용어 한눈에}가 최상위 절로 올라왔다.</b> 전에는
     * 본론 끝의 {@code ### } 소제목이었다. 사용자가 프롬프트를 다듬으면서 <b>독립된 절</b>로
     * 승격하고 자리도 {@code ## 실무에서는 이렇게 쓴다} 바로 앞으로 못 박았다 —
     * 글 전체를 복습하는 표인데 마지막 본론 섹션에 딸린 표처럼 보이던 것이 이유다.
     * 필수 절 목록에 들어왔으니 이제 없으면 <b>승인이 막힌다</b>. 경고로 두던 것을 올린 것은
     * 이 표가 초급 재료의 집합소여서다 — 없으면 다음 날 초급 출제가 그만큼 빈다.
     * (심화편도 최상위 절이고, 2026-11-08부터 입문편과 같은 자리(본론 뒤, 실무 절 앞)에 둔다.
     * 앞머리에 두면 독자가 본론보다 표를 먼저 읽어야 했다.)
     *
     * <p><b>2026-09-03에 셋을 심화편으로 보내고 둘을 새로 넣었다.</b> 나간 것은
     * {@code ## 언제 깨지는가}·{@code ## 면접에서 이렇게 물어본다}·{@code ## 면접 한 줄 요약}이고,
     * 들어온 것은 {@code ## 자주 하는 오해}와 {@code ## 한 줄로 정리하면}이다.
     * 앞의 둘이 이 문서의 난이도를 끌어올리던 자리였고(클래스 주석의 09-03 개정 참고),
     * 뒤의 둘은 그 자리를 비운 뒤에도 글이 <b>끝맺음을 갖도록</b> 넣었다 —
     * 「흔한 오해」는 원래 {@code ## 언제 깨지는가} 안에 있어 함께 딸려 나갈 뻔했는데,
     * 초급자가 가장 값을 보는 절이라 독립시켜 입문편에 남겼다.
     */
    public static final List<String> BEGINNER_REQUIRED_SECTIONS = List.of(
            "## 바탕이 되는 개념",
            "## 무엇이고 왜 필요한가",
            "## 실무에서는 이렇게 쓴다",
            "## 정리",
            "### 용어 한눈에"
    );

    /** 절을 합치기 전 입문편의 필수 절. 이미 나간 문서와 대기 중인 초안을 막지 않으려고 남긴다. */
    public static final List<String> LEGACY_BEGINNER_REQUIRED_SECTIONS = List.of(
            "## 핵심 요약",
            "## 바탕이 되는 개념",
            "## 무엇인가",
            "## 왜 필요한가",
            "## 용어 한눈에",
            "## 실무에서는 이렇게 쓴다",
            "## 자주 하는 오해",
            "## 한 줄로 정리하면"
    );

    /** 옛 입문편을 가르는 절. 새 구조에는 이 제목이 없다. */
    private static final Pattern LEGACY_BEGINNER_HEADING = Pattern.compile("(?m)^## 무엇인가");

    /**
     * 심화편의 필수 절 — {@code ## 핵심 요약} 하나를 빼면 입문편과 <b>이름이 겹치지 않는다</b>.
     *
     * <p>요약만 예외인 이유: 두 편 모두 글이라 결론을 먼저 주는 자리가 필요하고, 그 절은
     * 편을 가리는 데 쓰이지 않는다({@link #editionOf}는 실패 조건 절 하나만 본다).
     * 나머지가 겹치면 두 가지가 동시에 망가진다. 첫째, {@code DraftGeneratorCli.hasMaterialFor}가
     * 고급 재료를 입문편에서도 찾아내 잘못된 편을 근거로 삼는다. 둘째, 검증기가 "어느 편인지"를
     * 절 이름으로 되짚을 수 없게 된다 — 지금은 {@code ## 어떤 때 통하지 않는가}(또는 그
     * 옛 이름 {@link #LEGACY_FAILURE_MODE_SECTION})가 있으면 심화편이라고 단정할 수 있고,
     * 그 단정이 {@link #editionOf}의 근거다.
     *
     * <p>{@code ## 이 글을 읽기 전에}는 입문편으로 가는 다리다. 심화편은 자기완결적이지 않다는
     * 것을 <b>독자에게 먼저 알리는</b> 자리이자, 모델에게 "여기서부터는 앞 글을 전제해도 된다"고
     * 허락하는 자리이기도 하다. 이 절이 없으면 모델은 안전한 쪽으로 기울어 배경 설명을 다시 쓴다.
     *
     * <h2>2026-09-14 — {@code ## 실제로는 어디에서 만나는가}를 더했다</h2>
     *
     * <p><b>중급 문제가 이 편으로 옮겨 오기 때문이다.</b> 전에는 이 편이 고급 3문제만 떠받쳤는데,
     * 10,394자로 3문제면 <b>문제당 3,465자</b>다. 입문편이 955자로 12문제를 만드는 것과 견주면
     * 재료가 3.6배 남아돌았다. 남는 지면은 쓰이지 않는 것으로 끝나지 않는다 — 모델이 그 지면을
     * 채우려고 <b>점점 위로 올라간다</b>. 09-14 실물(시간 복잡도)에서 Θ 표기와 상각 분석이
     * 나온 것이 그 결과다. 입문편이 개념을 다 써 버렸으니 남은 방향이 위밖에 없었다.
     *
     * <p><b>중급이 붙으면 바닥이 생긴다.</b> 같은 문서로 중급도 내야 하면, 글이 너무 어려워지는
     * 순간 중급을 만들 수 없다. 프롬프트로 "어렵게 쓰지 마라"라고 타이르는 것보다 이런 구조적
     * 제동이 잘 듣는다 — 이 저장소가 여러 번 확인한 것이다(규칙보다 규칙이 존재하는 자리).
     *
     * <p><b>왜 {@code ## 언제 깨지는가}를 나눠 쓰지 않고 절을 새로 두는가.</b> 그 절은 "깨지는
     * 조건"만 담는다. 중급은 <b>멀쩡히 돌아가는 동안</b> 이 개념이 어디에 쓰이는지를 묻는
     * 난이도다({@code SOURCE_SECTIONS}의 중급 항목이 원래 {@code ## 실무에서는 이렇게 쓴다}였던
     * 이유). 한 절에 둘을 섞으면 중급 문제가 고급 재료로 만들어져 난이도가 뒤섞인다.
     *
     * <p>이름을 입문편의 {@code ## 실무에서는 이렇게 쓴다}와 다르게 지은 것은 <b>필수</b>다.
     * 두 편의 절 이름이 겹치는 순간 {@link #editionOf}가 편을 가리지 못하고
     * {@code DraftGeneratorCli.hasMaterialFor}가 엉뚱한 편을 근거로 삼는다(위 문단).
     */
    public static final List<String> ADVANCED_REQUIRED_SECTIONS = List.of(
            "## 이 글을 읽기 전에",
            "## 실무에서 어디에 나타나는가",
            "## 어떤 때 통하지 않는가",
            "## 면접에서 이렇게 물어본다",
            "## 심화편 정리"
    );

    /** 절을 합치기 전 심화편의 필수 절. 이미 나간 문서와 대기 중인 초안을 막지 않으려고 남긴다. */
    public static final List<String> LEGACY_ADVANCED_REQUIRED_SECTIONS = List.of(
            "## 핵심 요약",
            "## 이 글을 읽기 전에",
            "## 실무에서 어디에 나타나는가",
            "## 어떤 때 통하지 않는가",
            "## 면접에서 이렇게 물어본다",
            "## 면접 한 줄 요약"
    );

    /** 옛 심화편을 가르는 절. 새 구조에는 이 제목이 없다. */
    private static final Pattern LEGACY_ADVANCED_HEADING = Pattern.compile("(?m)^## 면접 한 줄 요약");

    /**
     * 같은 두 절의 <b>옛 이름</b> — 2026-09-16 이전에 나간 문서가 쓰던 것.
     *
     * <p><b>왜 지우지 않고 남기나.</b> 이름을 바꾼 날 이미 나가 있던 심화편이 14편,
     * 그 이름을 인용한 문제 초안이 15개다. 새 이름만 인정하면 그 문서들이 하루아침에
     * "그 난이도 재료 없음"이 되어 중급·고급이 근거 없는 폴백으로 떨어진다. 오류가 나지
     * 않고 그럴듯한 문제가 계속 나오므로, 사람이 읽기 전까지 아무도 모른다 —
     * 이 저장소가 2026-08-15에 절 이름을 바꾸며 실제로 겪은 사고다.
     *
     * <p><b>쓰는 쪽과 안 쓰는 쪽.</b> 판정하는 자리({@link #editionOf},
     * {@code DifficultyMaterialRule}, {@code SourceQuoteRule}, 검증기)는 두 이름을 다 받는다.
     * 새로 나가는 프롬프트는 새 이름만 쓴다 — 두 이름이 한 문서에 섞이면 같은 자리를
     * 두 이름으로 부르게 되고, 편 판정의 근거가 흐려진다.
     *
     * <p>언제 지울 수 있는지는 정하지 않았다. 문서 14편이 살아 있는 한 그날이 오지 않는다.
     */
    public static final String LEGACY_REAL_WORLD_SECTION = "## 실제로는 어디에서 만나는가";
    public static final String LEGACY_FAILURE_MODE_SECTION = "## 언제 깨지는가";

    /**
     * 위 둘을 한 묶음으로 — "이건 옛 이름인가"를 묻는 곳이 여럿이라 목록으로도 둔다.
     * 부르는 쪽이 각자 {@code List.of(...)}를 만들면 나중에 하나를 더 넣을 때 한 곳이 빠진다.
     */
    public static final List<String> LEGACY_SECTIONS =
            List.of(LEGACY_REAL_WORLD_SECTION, LEGACY_FAILURE_MODE_SECTION);

    /**
     * 개념편의 필수 절(2026-12-03). 절 제목은 "## 개념 정의 — 한 줄" 꼴이라 앞부분만 본다 —
     * 검증기의 제목 검사가 줄 처음부터 앞부분이 같은지만 보므로 그대로 맞는다.
     * {@code ## 선행 개념}은 알아야 할 것이 없으면 빼는 절이라 넣지 않는다.
     * 입문편·심화편 절과 이름이 겹치지 않아야 {@link #editionOf}가 편을 가린다.
     */
    public static final List<String> CONCEPT_REQUIRED_SECTIONS = List.of(
            "## 개념 정의",
            "## 필요한 이유",
            "## 동작 원리",
            "## 역할과 한계",
            "## 직접 확인",
            "## 이해 점검",
            "## 이어지는 질문",
            "## 참고 자료"
    );

    /** 개념편에만 있는 절. 이 절이 있으면 개념편이다. */
    public static final String CONCEPT_MARKER_SECTION = "## 개념 정의";
    private static final Pattern CONCEPT_MARKER = Pattern.compile("(?m)^" + Pattern.quote(CONCEPT_MARKER_SECTION));

    /** 편에 해당하는 필수 절 목록. */
    public static List<String> requiredSections(DocumentEdition edition) {
        return switch (edition) {
            case CONCEPT -> CONCEPT_REQUIRED_SECTIONS;
            case BEGINNER -> BEGINNER_REQUIRED_SECTIONS;
            case ADVANCED -> ADVANCED_REQUIRED_SECTIONS;
        };
    }

    /** 본문이 그 편의 옛 구조면 옛 필수 절을, 아니면 지금 필수 절을 돌려준다. */
    public static List<String> requiredSections(DocumentEdition edition, String structure) {
        if (edition == DocumentEdition.BEGINNER && LEGACY_BEGINNER_HEADING.matcher(structure).find()) {
            return LEGACY_BEGINNER_REQUIRED_SECTIONS;
        }
        if (edition == DocumentEdition.ADVANCED && LEGACY_ADVANCED_HEADING.matcher(structure).find()) {
            return LEGACY_ADVANCED_REQUIRED_SECTIONS;
        }
        return requiredSections(edition);
    }

    /** 심화편에만 있는 절 이름. 이 절이 있으면 심화편이다. */
    public static final String FAILURE_MODE_SECTION = "## 어떤 때 통하지 않는가";

    /**
     * 본문만 보고 어느 편인지 가려낸다 — 편 정보가 <b>따로 전달되지 않는 경로</b>를 위한 것이다.
     *
     * <p>승인 화면은 초안 한 건을 받아 검증기에 넘길 뿐이라 그 초안이 어느 편인지 모른다.
     * 초안 테이블에 칸을 하나 더 두는 대안도 있었지만, 이 저장소의 오랜 규칙이
     * <b>파생 가능한 값은 저장하지 않는다</b>는 것이다 — 편은 본문에서 곧바로 읽힌다.
     * 칸을 두면 흡수 때 잘못 채워진 값과 본문이 어긋난 채로 굳는 경로가 새로 생긴다.
     *
     * <p>판정 근거는 심화편 전용 절 하나다. {@link #ADVANCED_REQUIRED_SECTIONS}가 입문편과
     * 이름을 겹치지 않게 유지하는 한 이 판정은 틀리지 않는다.
     */
    public static DocumentEdition editionOf(String contentMd) {
        if (contentMd == null) {
            return DocumentEdition.BEGINNER;
        }
        // 새 이름과 옛 이름을 모두 표지로 인정한다 — 왜인지는 LEGACY_FAILURE_MODE_SECTION 주석에.
        // 이 판정이 틀리면 나가 있는 문서 14편이 입문편이 되고 고급 날이 통째로 폴백이 된다.
        if (contentMd.contains(FAILURE_MODE_SECTION) || contentMd.contains(LEGACY_FAILURE_MODE_SECTION)) {
            return DocumentEdition.ADVANCED;
        }
        // 개념편은 줄 처음의 제목만 본다. 입문편 본문이 "개념 정의"를 문장으로 쓸 수 있어서다
        return CONCEPT_MARKER.matcher(contentMd).find() ? DocumentEdition.CONCEPT : DocumentEdition.BEGINNER;
    }

    private final String model;

    /**
     * 분야 이름·경계 힌트를 읽는 창구. 예전에는 이름은 {@code DefaultDomains}에, 힌트는
     * {@code switch}로 코드에 박혀 있었는데, 둘 다 생성 품질을 직접 흔드는 값인데도 고치려면
     * 재배포가 필요했다. 이제 관리자 화면에서 고치고 {@code generated/_domain-settings.json}으로
     * 배치까지 나른다(docs/21).
     *
     * <p>문제 생성기와 같은 값을 쓴다 — 한쪽만 바뀌면 "문서는 절차를 썼는데 문제는 부하를
     * 묻는" 어긋남이 생긴다(위 클래스 주석의 09-03 개정과 같은 이유). 앱에서는 두 생성기가
     * 같은 구현체({@code DomainSettingService})를 받으므로 같은 순간에 같은 값을 읽는다.
     *
     * <p><b>값이 아니라 창구(카탈로그)를 들고, 프롬프트를 짜는 순간 {@link DomainCatalog#displayName}·
     * {@link DomainCatalog#hints()}로 읽는다.</b> 이유는 {@link ClaudeProblemGenerator}의 같은
     * 필드와 같다 — 생성자에서 한 번 읽어 굳히면 화면에서 고친 이름·힌트가 앱을 재시작해야
     * 반영된다. 이름을 {@code DefaultDomains}에서 직접 읽던 옛 경로가 바로 "화면에서 분야명을
     * 바꿔도 프롬프트는 옛 이름"이던 버그였다(스펙 6절, Task 4).
     */
    private final DomainCatalog domainCatalog;

    /**
     * 설정을 못 읽는 자리(테스트·평가 CLI)에서 쓰는 생성자 — 내장 이름·힌트로 돈다.
     *
     * <p><b>스프링이 쓰는 생성자가 아니다.</b> 전에는 여기에 {@code @Autowired}·{@code @Value}가
     * 붙어 있어 앱 안의 문서 생성(관리자 "생성 실행"·문서 업로드)이 화면에서 고친 힌트를 무시하고
     * 늘 내장값을 썼다(최종 리뷰 Important 2). 지금은
     * {@link #ClaudeDocumentGenerator(String, DomainCatalog)}가 빈 생성을 맡는다.
     * 테스트가 DB 없이 {@code new}로 만들기 때문에 남겨 둔다.
     */
    public ClaudeDocumentGenerator(String model) {
        this(model, DefaultDomains.catalog());
    }

    /**
     * <b>스프링 빈을 만드는 생성자.</b> 앱에서는 {@code DomainSettingService}가
     * {@link DomainCatalog}를 구현해 DB의 이름·힌트를 내준다. 배치 CLI({@code DraftGeneratorCli})도
     * <b>같은 생성자</b>를 쓴다 — {@code _domain-settings.json}을 읽은 {@code DomainSettings}가
     * 또 하나의 {@link DomainCatalog} 구현이기 때문이다(문제 생성기와 같은 판단).
     *
     * <p>{@code @Autowired}는 <b>이 생성자 하나에만</b> 붙인다 — 이유는
     * {@link ClaudeProblemGenerator}의 같은 생성자와 같다. 생성자가 여럿이라 표시가 둘 이상이거나
     * 하나도 없으면 컨텍스트가 안 뜬다(커밋 9aaea73에서 실제로 겪음).
     */
    @Autowired
    public ClaudeDocumentGenerator(@Value("${llm.generation.model:claude-opus-5}") String model,
                                   DomainCatalog domainCatalog) {
        this.model = model;
        this.domainCatalog = domainCatalog;
    }

    @Override
    public GeneratedDocumentItem generate(DomainCode domain, String topic,
                                          List<String> avoidTitles, List<String> preferredTags) {
        return generate(domain, topic, null, avoidTitles, preferredTags);
    }

    @Override
    public GeneratedDocumentItem generate(DomainCode domain, String topic, TopicBrief brief,
                                          List<String> avoidTitles, List<String> preferredTags) {
        GeneratedDocumentItem item = call(BEGINNER_SYSTEM_PROMPT,
                buildPrompt(domain, topic, brief, avoidTitles, preferredTags),
                DocumentEdition.BEGINNER);
        return withTopicBox(item, brief == null ? null : brief.beginnerTopicBox());
    }

    /**
     * 입문편 — 개념편이 있으면 그 본문을 받아 정의·필요성·비유를 다시 쓰지 않는다(설계 2026-12-03 5장).
     * 제목과 slug도 개념편 것을 쓴다. 세 편이 slug로 짝을 찾기 때문이다({@code DocumentEditions}).
     *
     * @param concept 같은 주제의 개념편. {@code null}이면 지금까지의 입문편과 요청이 글자 하나 다르지 않다
     */
    public GeneratedDocumentItem generate(DomainCode domain, String topic, TopicBrief brief,
                                          List<String> avoidTitles, List<String> preferredTags,
                                          GeneratedDocumentItem concept) {
        if (!hasBody(concept)) {
            return generate(domain, topic, brief, avoidTitles, preferredTags);
        }
        String slug = DocumentEditions.baseSlugOf(concept.slug());
        GeneratedDocumentItem item = call(BEGINNER_SYSTEM_PROMPT,
                buildPrompt(domain, topic, brief, avoidTitles, preferredTags) + conceptBlock(concept, slug),
                DocumentEdition.BEGINNER);
        return withIdentity(withTopicBox(item, brief == null ? null : brief.beginnerTopicBox()),
                concept.title(), slug);
    }

    /**
     * 개념편 — 서버를 모르는 독자가 처음 읽는 짧은 글(설계 2026-12-03). 사람이 쓴 개념편 글의 주제가 있어야 한다.
     *
     * @param request 기존 입문편을 이을 때의 제목·slug와, 같은 노선 다른 역 개념편의 재료
     */
    public GeneratedDocumentItem generateConcept(DomainCode domain, String topic, TopicBrief brief,
                                                 List<String> avoidTitles, List<String> preferredTags,
                                                 ConceptRequest request) {
        if (brief == null || !brief.hasConceptTopicBox()) {
            throw new BusinessException(ErrorCode.LLM_003, "개념편을 만들려면 개념편 글의 주제가 필요해요.");
        }
        ConceptRequest req = request == null ? ConceptRequest.EMPTY : request;
        GeneratedDocumentItem item = call(CONCEPT_SYSTEM_PROMPT,
                buildConceptPrompt(domain, topic, brief, avoidTitles, preferredTags, req),
                DocumentEdition.CONCEPT);
        item = withTopicBox(item, brief.conceptTopicBox());
        if (item == null) {
            return null;
        }
        // 모델이 꼬리를 빠뜨리면 개념편이 입문편 slug를 차지한다. 그러면 입문편이 같은 slug로 들어와 짝이 겹친다
        String base = req.baseSlug() != null ? req.baseSlug() : DocumentEditions.baseSlugOf(item.slug());
        return withIdentity(item, req.fixedTitle() != null ? req.fixedTitle() : item.title(),
                DocumentEditions.conceptSlugOf(base));
    }

    /**
     * 개념편 요청의 바뀌는 값.
     *
     * @param baseSlug   이미 나간 입문편 slug. 있으면 개념편 slug는 이것에 꼬리를 붙인다
     * @param fixedTitle 이미 나간 입문편 제목. 있으면 그대로 쓴다
     * @param earlier    같은 노선 앞 역 개념편 — [코스 앞 글]
     * @param others     같은 노선 다른 역 개념편 — [이미 쓴 비유와 화면]
     */
    public record ConceptRequest(String baseSlug, String fixedTitle,
                                 List<ConceptMaterials.Material> earlier, List<ConceptMaterials.Material> others) {
        public static final ConceptRequest EMPTY = new ConceptRequest(null, null, List.of(), List.of());

        public ConceptRequest {
            earlier = earlier == null ? List.of() : List.copyOf(earlier);
            others = others == null ? List.of() : List.copyOf(others);
        }
    }

    private static boolean hasBody(GeneratedDocumentItem item) {
        return item != null && item.contentMd() != null && !item.contentMd().isBlank();
    }

    /**
     * 제목·slug를 정해 둔 값으로 맞춘다. 프롬프트로도 시키지만 slug가 어긋나면 편끼리 짝을 못 찾고,
     * 어긋나도 화면은 멀쩡히 떠서 아무도 모른다. 본문 맨 위 H1도 함께 바꾼다.
     */
    public static GeneratedDocumentItem withIdentity(GeneratedDocumentItem item, String title, String slug) {
        if (item == null) {
            return null;
        }
        String body = item.contentMd();
        if (body != null && title != null) {
            body = H1_LINE.matcher(body).replaceFirst(java.util.regex.Matcher.quoteReplacement("# " + title));
        }
        return new GeneratedDocumentItem(title != null ? title : item.title(),
                slug != null ? slug : item.slug(), body, item.tags());
    }

    private static final Pattern H1_LINE = Pattern.compile("(?m)^# .*$");

    /** 사람이 쓴 글의 주제로 모델이 쓴 상자를 바꿔 끼운다 — 모델은 옮겨 적다가 조금씩 고친다 */
    static GeneratedDocumentItem withTopicBox(GeneratedDocumentItem item, String box) {
        if (item == null || box == null || box.isBlank()) {
            return item;
        }
        return new GeneratedDocumentItem(item.title(), item.slug(),
                TopicBoxes.apply(item.contentMd(), box), item.tags());
    }

    /**
     * 심화편 — <b>입문편 전문을 입력으로 받는다</b>. 이것이 2026-09-03 분할의 핵심이다.
     *
     * <p>주제·중복 회피 목록을 받지 않는 이유: 둘 다 입문편이 이미 결정했다. 여기서 다시 주면
     * 심화편이 <b>다른 주제로 흘러가는</b> 길이 열린다 — 두 편은 같은 주제의 1부·2부여야 한다.
     *
     * <p>본문을 통째로 넘기는 비용은 입력 토큰뿐이다(13,000자면 대략 20,000토큰).
     * 요약해서 넘기는 대안을 버린 이유는 이 요청의 목적이 <b>"이미 푼 용어를 다시 풀지 않는 것"</b>
     * 인데, 요약에는 그 용어 목록이 정확히 남지 않기 때문이다. 요약으로 줄인 토큰만큼
     * 심화편이 배경 설명을 되풀이하면 오히려 출력 토큰에서 더 쓴다.
     *
     * @param beginner 같은 주제의 입문편(방금 생성한 것). {@code null}이면 호출부의 실수다
     */
    @Override
    public GeneratedDocumentItem generateAdvanced(DomainCode domain, GeneratedDocumentItem beginner,
                                                  List<String> preferredTags) {
        return generateAdvanced(domain, beginner, null, preferredTags);
    }

    @Override
    public GeneratedDocumentItem generateAdvanced(DomainCode domain, GeneratedDocumentItem beginner,
                                                  TopicBrief brief, List<String> preferredTags) {
        if (beginner == null || beginner.contentMd() == null || beginner.contentMd().isBlank()) {
            throw new BusinessException(ErrorCode.LLM_003, "심화편을 만들려면 입문편 본문이 필요해요.");
        }
        GeneratedDocumentItem item = call(ADVANCED_SYSTEM_PROMPT,
                buildAdvancedPrompt(domain, beginner, brief, preferredTags),
                DocumentEdition.ADVANCED);
        return withTopicBox(item, brief == null ? null : brief.advancedTopicBox());
    }

    /**
     * 주제마다 정한 입문편 코드 예제 개수(V69)를 싣는다. 시스템 지시의 "2개까지"는 모든 주제가 함께 쓰는
     * 글이라 바꿀 수 없어, 요청에 이 주제의 수를 적고 그쪽을 따르게 한다. {@code null}이면 싣지 않는다.
     */
    static void appendCodeExampleLimit(StringBuilder sb, Integer count) {
        if (count == null) {
            return;
        }
        sb.append("[코드 예제 개수]\n");
        sb.append(count == 0
                ? "이 주제에는 코드 예제를 넣지 마라. 시스템 지시의 [코드 예제] 개수보다 이 줄이 앞선다.\n\n"
                : "이 주제는 코드 예제를 %d개까지 넣는다. 시스템 지시의 \"2개까지\" 대신 이 수를 따른다. 개수를 채우려고 넣지는 마라.\n\n"
                        .formatted(count));
    }

    /**
     * 사람이 쓴 글의 주제를 프롬프트에 싣는다. 상자는 코드가 끼우지만, 모델이 이 글을 봐야
     * 본문이 이 글이 던진 질문에 맞춰 나온다.
     */
    static void appendTopicBox(StringBuilder sb, String box) {
        if (box == null || box.isBlank()) {
            return;
        }
        sb.append("""
                [글의 주제 — 사람이 쓴 글]
                아래 글이 이 문서 맨 앞 「글의 주제」 상자에 그대로 들어간다. 상자에는 이 글을 옮겨 적는다.
                본문은 이 글이 던진 질문에 답하는 데만 쓴다. 이 글이 약속하지 않은 이야기는 넣지 마라.
                맺음 절의 결론은 이 글이 던진 질문의 답이어야 한다.
                --- 글의 주제 시작 ---
                """);
        sb.append(box.strip()).append("\n--- 글의 주제 끝 ---\n\n");
    }

    /**
     * 실제 API 호출 — 두 편이 <b>시스템 프롬프트와 user 메시지만</b> 다르다.
     *
     * <p>편마다 메서드를 통째로 복제하지 않은 이유: 모델·토큰 상한·사고 설정·예외 변환은
     * 편과 아무 상관이 없다. 복제하면 다음에 한쪽만 고쳐서 어긋난다 —
     * {@code ClaudeProblemGenerator}가 업로드 경로를 갈랐을 때 내린 것과 같은 판단이다
     * (양식에 묶인 곳만 가른다).
     */
    /**
     * 문서를 쓸 때의 사고 수준. Opus 5.5는 정하지 않으면 medium이다(Opus 5는 high였다).
     * 두 프롬프트는 high일 때 맞춘 것이라 명시한다. 사고 토큰만큼 출력 요금이 는다.
     */
    static final OutputConfig.Effort EFFORT = OutputConfig.Effort.HIGH;

    private GeneratedDocumentItem call(String systemPrompt, String userMessage, DocumentEdition edition) {
        StructuredMessageCreateParams<GeneratedDocumentItem> params = ClaudeCalls.withEffort(MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                // 개념 문서 쓰기는 "무엇을 넣고 무엇을 뺄지"를 계속 저울질하는 작업이라 사고가 도움이 된다.
                // 문제 생성과 같은 판단(ClaudeProblemGenerator 주석)이므로 설정도 같게 둔다.
                .thinking(ThinkingConfigAdaptive.builder().build())
                .system(systemPrompt)
                .outputConfig(GeneratedDocumentItem.class)
                .addUserMessage(userMessage)
                .build(), EFFORT);

        try {
            return java.util.Optional.ofNullable(ClaudeCalls.create(
                            "문서 생성(" + edition.getDisplayName() + ")", params).value())
                    .orElseThrow(() -> new BusinessException(ErrorCode.LLM_003,
                            "모델 응답에 문서가 없어요(%s).".formatted(edition.getDisplayName())));
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 호출 실패(문서 생성 {}): status={}, message={}",
                    edition, e.statusCode(), e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "Claude API 오류: " + e.getMessage());
        } catch (AnthropicIoException e) {
            log.warn("Claude API 네트워크 오류(문서 생성 {}): {}", edition, e.getMessage());
            throw new BusinessException(ErrorCode.LLM_003, "네트워크 오류로 문서 생성에 실패했어요.");
        }
    }

    /* ── 프롬프트 ─────────────────────────────────────────────── */

    /**
     * 시스템 프롬프트 — 역할·문서 구조·난이도 재료·금지 사항. 요청마다 바뀌는 값(분야·주제·회피 목록)은
     * user 메시지로 분리한다(프롬프트 캐시가 앞부분을 재사용할 수 있는 배치 — 문제 생성과 동일).
     *
     * <p>가장 중요한 절은 <b>[난이도 재료]</b>다. "셋 중 하나라도 빠지면 그 난이도의 문제를 만들 수 없다"는
     * 문장이 핵심인데, 규칙만 주는 것보다 <b>규칙이 존재하는 이유</b>를 함께 주면 훨씬 잘 지켜지기 때문이다.
     * 같은 이유로 새로 넣은 절에도 제목 옆에 이유를 달았다("이 문서의 독자는 그 용어를 오늘 처음 듣는다").
     *
     * <p>package-private인 이유는 테스트에서 {@link #BEGINNER_REQUIRED_SECTIONS}와의 일치를
     * 확인하기 위해서다.
     *
     * <p><b>2026-09-03: 심화편을 갈라내면서 이 프롬프트가 입문편 전용이 됐다.</b> 가장 크게
     * 바뀐 것은 「### 용어 한눈에」다 — 전에는 "10행 이상, 앞에서 이미 정의한 용어로 채우지
     * 마라"라고 <b>새 용어 10개를 강제</b>했는데, 그 자리가 09-03 실물에서 용어 폭증의 진원지였다.
     * 이제는 정반대로 "이 글에서 이미 푼 용어만 올려라"라는 복습표다.
     * 뒤쪽 절이 쓸 새 용어를 미리 올려 두던 원래 목적은 심화편이 <b>입문편 전문을 입력으로
     * 받는 것</b>으로 대신한다.
     */
    static final String BEGINNER_SYSTEM_PROMPT = Prompts.load("document/beginner-system.txt");

    /**
     * 심화편 시스템 프롬프트 — 입문편을 읽고 온 독자를 전제한다.
     *
     * <p><b>이 프롬프트의 성패는 "다시 설명하지 않게 만드는 것"에 달렸다.</b> 모델에게는
     * 배경을 한 번 더 깔아 주는 쪽이 언제나 안전한 선택이라, 그냥 두면 심화편의 앞 절반이
     * 입문편 요약이 된다. 막는 장치가 셋이다 — ① {@code ## 이 글을 읽기 전에}라는 <b>되풀이를
     * 몰아넣을 자리</b>를 명시적으로 주고(자리가 있어야 나머지가 깨끗해진다, 8/18의 「용어
     * 한눈에」와 같은 처방), ② user 메시지로 입문편 전문을 주어 무엇이 이미 설명됐는지
     * 판정 가능하게 하고, ③ [금지]에 입문편 절 제목을 못 박는다.
     *
     * <p><b>「언제 깨지는가」에 "그 런타임에서 실제로 만나는 것부터"를 넣은 이유</b>: 09-03
     * 실물의 11개 중 다섯이 자바 개발자가 만날 일 없는 C 영역이었다. 개수만 박으면 모델은
     * 채우기 쉬운 것부터 채우고, 교과서적인 항목이 언제나 채우기 쉽다. 순서를 지정하는 것이
     * 개수를 줄이는 것보다 낫다 — 줄이면 8/14에 겪은 "고급 날 빈손"으로 되돌아간다.
     *
     * <h2>2026-09-04 개정 — 사용자가 다듬은 안을 반영했다</h2>
     *
     * <p><b>「용어 한눈에」를 본론 안의 {@code ###} 소제목에서 최상위 절로 올렸다.</b> 입문편이
     * 09-03에 겪은 것과 같은 사고다 — 소제목으로 두면 <b>마지막 본론 섹션에 딸린 표</b>로 읽혀
     * 그 섹션의 용어만 올라온다. 자리를 최상위로 올리고 실패 조건 절 바로 앞으로 위치까지
     * 못 박은 것은 이 표가 <b>글 전체의 용어</b>를 받는 자리라는 뜻이다.
     * 대신 상한을 없앴다("20행을 넘으면 표가 아니라 본론을 줄여라") — 표 행수는 증상이고
     * 원인은 본론이 넓은 것이라, 증상 쪽에 상한을 걸면 정의가 사라진다.
     *
     * <h2>2026-09-16 — 「용어 한눈에」를 글 앞머리로 다시 옮겼다</h2>
     *
     * <p>사용자가 09-15 Flyway 심화편을 손으로 고치며 표를 {@code ## 이 글을 읽기 전에} 바로
     * 뒤로 올리고 "먼저 이 글에 나오는 말부터 풀어 둔다. 아래 절에서 막히면 여기로 돌아오면
     * 된다"를 첫 줄에 붙였다. 프롬프트를 그 모양으로 맞춘다.
     *
     * <p><b>09-04의 판단과 어긋나지 않는다.</b> 그때 못 박은 것은 "정의가 용어보다 늦게 나오면
     * 안 된다"였고, 앞머리는 그 조건을 더 세게 만족한다. 바뀐 것은 표의 <b>성격</b>이다 —
     * 본론이 정의한 것을 걷어 오는 표에서, 뒤에 나올 말을 <b>먼저 푸는</b> 표가 됐다.
     * 그래서 "본론에서 정의한 용어를 여기 올리고"를 걷어냈다. 본론이 아직 안 나왔으니
     * 걷어 올 것이 없다.
     *
     * <p><b>입문편은 그대로 둔다.</b> 자리가 두 편에서 다른 것은 실수가 아니라 독자가 달라서다.
     * 심화편 독자는 입문편을 읽고 오므로 낯선 말 열두 개를 먼저 훑어도 걸린다. 입문편 독자는
     * 아무것도 모르는 채 오는데, 그에게 앞머리 용어표는 뜻이 안 걸리는 말의 벽이다. 게다가
     * 입문편에는 {@code ## 바탕이 되는 개념}이 이미 "뒤에서 이름만으로 쓸 용어를 여기서 전부
     * 푼다"를 맡고 있어, 표를 올리면 두 절이 한 자리를 두고 겨룬다(08-23에 겪은 구도).
     *
     * <p><b>대가</b>: "표가 못 다 한 설명을 몰아넣는 창고가 된다"는 걱정을 프롬프트의
     * <b>"표는 설명을 대신하지 못한다"</b>로 막는다. 문구로 막는 규칙이라 실물로 확인해야 한다.
     * 이를 세던 검사(복습표 검사)는 표 칸을 용어로 잘못 읽어 2026-11-13에 뺐다.
     *
     * <p><b>{@code ## 언제 깨지는가} 항목을 "세 줄"에서 "정확히 세 문장"으로 바꿨다.</b> 줄은
     * 모델이 개행으로 세고 문장은 마침표로 센다. 09-03 실물에서 한 줄에 두세 문장을 욱여넣어
     * 사실상 여섯 문장짜리 항목이 나왔다. 라벨("원인:", "대응책:") 금지도 같은 자리를 막는다.
     *
     * <p><b>사용자 안에서 두 곳만 배선에 맞춰 고쳤다.</b> ① 원안은 본문 맨 위에 {@code ---}로
     * 감싼 머리말 블록을 요구했는데, 이 파이프라인은 title·slug·tags를 <b>구조화 출력 필드</b>로
     * 받는다({@link GeneratedDocumentItem}). 그대로 시켰다면 {@code contentMd} 첫 줄에
     * {@code title: "..."}이 <b>글자 그대로 찍혀</b> 화면에 나온다. 규칙(제목 동일·slug 꼬리·
     * 태그 승계)은 그대로 두고 낼 곳만 필드로 바꿨다. ② 원안에서 {@code [금지]}가 통째로
     * 빠졌는데, 그중 HTML 태그 금지는 {@code DocumentDraftValidator.checkHtmlTags}라는
     * <b>차단</b> 규칙과 짝이다. 프롬프트에서 빼면 모델이 꺾쇠를 쓰고 그 문서가 통째로 막힌다 —
     * 하루치 생성을 버리는 값이라 남겼다.
     */
    static final String ADVANCED_SYSTEM_PROMPT = Prompts.load("document/advanced-system.txt");

    /** 개념편 시스템 프롬프트(2026-12-03). 사람이 쓴 원본이다 — 설계 문서 4장과 짝이다. */
    static final String CONCEPT_SYSTEM_PROMPT = Prompts.load("document/concept-system.txt");

    /**
     * 사용자 메시지 — 분야, 주제, 글의 주제·작성 지시(대기열 주제일 때), 중복 회피 목록, 태그 후보.
     * 주제는 꼭 있어야 한다. 없으면 {@link IllegalArgumentException}.
     */
    String buildPrompt(DomainCode domain, String topic,
                       List<String> avoidTitles, List<String> preferredTags) {
        return buildPrompt(domain, topic, null, avoidTitles, preferredTags);
    }

    String buildPrompt(DomainCode domain, String topic, TopicBrief brief,
                       List<String> avoidTitles, List<String> preferredTags) {
        StringBuilder sb = new StringBuilder();
        // 이름·힌트는 <지금> 읽는다 — 굳혀 두면 화면에서 고친 값이 재시작 전까지 안 나간다.
        sb.append("분야: ").append(domainCatalog.displayName(domain))
                .append(domainCatalog.hints().hintFor(domain)).append('\n');

        // 모델 자동 선택은 2026-11-24에 없앴다 — 주제는 대기열(글의 주제 포함)이나 --topic에서만 온다
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("문서 주제가 필요합니다. 대기열이나 --topic으로 주제를 주세요.");
        }
        if (brief != null) {
            // 로드맵 주제는 이미 한 편 크기다. "범위 안에서 골라라"를 주면 한 번 더 좁혀
            // 엉뚱한 세부 주제를 쓰고, 기존 문서와 겹치지 말라는 규칙에 밀려 주제를 피해 간다.
            sb.append("주제: ").append(topic.trim()).append("\n\n");
            appendTopicBox(sb, brief.beginnerTopicBox());
            if (brief.hasMemoFields()) {
                sb.append("[작성 지시]\n").append(brief.forBeginner()).append('\n');
            }
            appendCodeExampleLimit(sb, brief.beginnerCodeExamples());
            // 대기열 주제는 글의 주제를 다 쓴 것만 꺼낸다(TopicQueue.next) — 질문의 뼈대는 늘 그 글이다
            sb.append("""
                    [주제 선정 원칙]
                    1. 위 주제를 그대로 쓴다. 이 안에서 더 좁은 주제를 다시 고르지 마라.
                    2. 독자는 컴퓨터 전공 지식 없이 이 분야를 순서대로 배워 가는 비전공자다.
                    3. "핵심 개념"은 본문에서 반드시 정의하고 넘어간다.
                    4. 「글의 주제」가 던진 질문을 본문이 답하는 순서의 뼈대로 삼는다.
                    5. "다루지 않을 것"은 이름만 꺼내고 깊게 들어가지 마라.
                    6. "실물"의 사실과 수치는 바꾸지 말고 그대로 쓴다.
                    7. 아래 목록에 같은 주제의 문서가 있어도 그래도 이 주제를 쓴다.
                       다만 그 문서의 각도를 되풀이하지 말고 위 질문들을 따른다.
                    """);
            if (brief.diagram() != null) {
                sb.append("8. \"그림\"에 적힌 그림은 반드시 손그림 자리로 남긴다. 필요하면 다른 손그림 자리를 더 넣어도 된다.\n");
            }
        } else {
            // 이 값은 대개 "Spring", "JVM 메모리" 같은 <범위>다(--topic으로 손으로 넣는다).
            // 그래서 "이 주제로 써라"가 아니라 "이 안에서 하나를 골라 써라"로 지시한다 —
            // 전자로 시키면 범위 전체를 개괄하는 문서가 나온다(분야만 던졌을 때와 같은 결함).
            //
            // 2026-09-03 후속: "한 편 크기"를 <판정 가능한 절차>로 바꿨다. 전에는 "한 편으로
            // 끝까지 파고들 수 있는 크기"라고만 적었는데, 그건 모델이 자기 감으로 재는 말이라
            // 매번 다른 크기가 나왔다. 이제는 ① 핵심 질문을 문장으로 적어 보게 하고
            // ② 물음표가 둘이면 넓다고 판정한다. 분량으로 좁음을 재던 ③은 2026-11-24에 뺐다 —
            // 시스템 프롬프트가 "분량은 정해 두지 않는다"로 바뀐 뒤 글자 수 지시와 어긋났다.
            //
            // (X) 예시를 캐시로 고른 이유: 이 저장소는 "예시가 규칙을 이긴다"를 두 번 확인했다.
            // 예시가 특정 분야 주제면 <다른 분야 요청에도 그 분야 냄새가 실린다>. 캐시는
            // 시스템 프롬프트가 이미 예시 주제로 쓰고 있어("캐시 스탬피드", "캐시 미스", TTL)
            // "이건 예시일 뿐"이라는 신호가 뚜렷하다. 가져다 쓰지 말라는 한 줄도 같이 붙인다.
            sb.append("주제 범위: ").append(topic.trim()).append("\n\n");
            sb.append("""
                    [주제 선정 원칙]
                    1. 이 범위 안에서 백엔드 면접에 자주 나오는 주제를 하나 골라 문서를 쓴다.
                    2. 범위 전체를 개괄하지 마라. "한 편 크기"란 하나의 핵심 질문에 대해
                       바탕 개념부터 동작까지 완결되게 답할 수 있는 크기다.
                       그 질문을 문장으로 적어 보고, 물음표 하나로 끝나지 않으면 아직 넓다.
                       (X) 캐시는 무엇이고 어떻게 무효화하는가 — 질문이 둘이다
                       (X) 특정 캐시 서버의 기본 만료 시간은 몇 초인가 — 한 문단이면 끝난다
                       형식만 참고하라. 주제(캐시)는 가져다 쓰지 마라.
                    3. 아래 목록과 겹치는 주제는 고르지 않는다.
                       같은 분야에 이미 문서가 있으면, 그 문서가 다룬 메커니즘과 겹치는 것도 고르지 않는다.
                    """);
        }

        appendAvoidAndTags(sb, avoidTitles, preferredTags);
        return sb.toString();
    }

    /** 중복 회피 목록과 태그 규칙 — 입문편과 개념편이 같은 글로 싣는다. */
    private static void appendAvoidAndTags(StringBuilder sb, List<String> avoidTitles, List<String> preferredTags) {
        // 중복 회피 — 제목 목록을 실물로 준다. "겹치지 마라"는 추상적 지시보다 훨씬 잘 지켜진다
        // (문제 생성의 중복 회피 목록과 같은 원리).
        //
        // 제목 앞의 [분야]는 스냅샷이 붙여 온다(ExistingDocumentsExporter). 여기서 붙이지 않는
        // 이유는 이 메서드가 받는 것이 문자열 목록뿐이고, 분야를 알려면 인자를 하나 더
        // 늘려야 하는데 그 값은 이미 파일에 있기 때문이다. 옛 스냅샷은 라벨 없이 그대로 실린다.
        if (avoidTitles != null && !avoidTitles.isEmpty()) {
            sb.append("\n[이미 문서가 있는 주제]\n");
            avoidTitles.forEach(t -> sb.append("- ").append(t).append('\n'));
        }

        // 태그를 자유롭게 만들게 두면 tcp / TCP / tcp-handshake 처럼 비슷한 태그가 계속 늘어난다.
        //
        // 1차 실물은 태그 3개를 <전부> 새로 만들었다(cache/system-design/performance). 기존 14개에
        // 캐시 관련이 없었으니 불가피한 면은 있지만, 이대로 두면 태그 목록이 문서 수만큼 늘어난다.
        // 그렇다고 "무조건 기존 것만"으로 막으면 <엉뚱한 태그를 억지로 붙이는> 더 나쁜 결과가 되므로,
        // 금지하는 대신 "비슷한 뜻의 태그를 새로 만드는 것"만 콕 집어 막았다 — 진짜 문제는 개수가
        // 아니라 같은 개념이 여러 이름으로 갈라지는 것이기 때문.
        if (preferredTags != null && !preferredTags.isEmpty()) {
            sb.append("\n[태그 부여 규칙]\n");
            sb.append("기존 태그: ").append(String.join(", ", preferredTags)).append('\n');
            sb.append("""
                    - 위 목록에서 우선 고른다.
                    - 마땅한 게 없을 때만 새로 만들되 1개까지다.
                      기존 태그와 뜻이 겹치는 태그는 만들지 않는다.
                    """);
        }
    }

    /**
     * 입문편에 붙이는 개념편 블록(설계 2026-12-03 5장). 시스템 프롬프트는 건드리지 않는다 —
     * 개념편이 없는 주제의 입문편 요청이 지금과 글자 하나 다르지 않아야 해서, 바뀌는 지시를 여기에 모은다.
     */
    static String conceptBlock(GeneratedDocumentItem concept, String slug) {
        return """

                [개념편 — 독자가 먼저 읽은 글]
                독자는 아래 개념편을 읽고 왔다. 이 글은 개념편 다음 단계다.
                이 글의 제목(title)은 반드시 "%s"다. 그대로 쓴다. slug는 반드시 "%s"다.
                본문 맨 위 H1도 위 제목과 같아야 한다.
                개념편에 나오는 정의·비유·필요한 이유는 <이미 끝난 것>이다. 아래 두 절은 시스템 지시 대신 이렇게 쓴다.
                - "## 바탕이 되는 개념": 개념편이 정의한 용어와 비유는 다시 풀지 말고 이름만 부른다.
                  본론이 이름만으로 쓸 용어 가운데 개념편에 없는 것만 푼다. 구성 요소 표는 그대로 둔다.
                  "이 절을 두껍게 지켜라"는 이 글에는 해당하지 않는다. 먼 배경에서 단계를 밟아 내려오는 길은 개념편이 이미 걸었다.
                - "## 무엇이고 왜 필요한가": 첫 문장 정의는 개념편의 정의를 한 문장으로 그대로 쓴다.
                  핵심 용어 목록에는 개념편에 없는 용어만 올린다. 비유는 개념편의 비유를 이어받고 새 비유를 세우지 마라.
                  지면은 무대를 세우고 그 무대에서 곤란한 일을 보여 주는 데 쓴다.
                절 이름은 바꾸지 마라. 화면과 문제 생성이 이 이름으로 절을 찾는다.
                --- 개념편 시작 ---
                """.formatted(concept.title(), slug)
                + concept.contentMd().strip()
                + "\n--- 개념편 끝 ---\n";
    }

    /**
     * 개념편 사용자 메시지 — 프롬프트 [작성 지시]·[코스 앞 글]·[이미 쓴 비유와 화면]이 가리키는 블록을 채운다.
     */
    String buildConceptPrompt(DomainCode domain, String topic, TopicBrief brief,
                              List<String> avoidTitles, List<String> preferredTags, ConceptRequest req) {
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("문서 주제가 필요합니다. 대기열이나 --topic으로 주제를 주세요.");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("분야: ").append(domainCatalog.displayName(domain))
                .append(domainCatalog.hints().hintFor(domain)).append('\n');
        sb.append("주제: ").append(topic.trim()).append("\n");
        if (req.baseSlug() != null) {
            sb.append("기본 slug: ").append(req.baseSlug()).append('\n');
        }
        if (req.fixedTitle() != null) {
            sb.append("이 글의 제목(title)은 반드시 \"").append(req.fixedTitle())
                    .append("\"다. 같은 주제의 입문편·심화편이 이미 이 제목을 쓴다.\n");
        }
        sb.append('\n');
        appendTopicBox(sb, brief.conceptTopicBox());
        if (brief.hasMemoFields()) {
            sb.append("[작성 지시]\n").append(brief.forConcept()).append('\n');
        }
        if (!req.earlier().isEmpty()) {
            sb.append("[코스 앞 글]\n");
            for (ConceptMaterials.Material m : req.earlier()) {
                sb.append("- ").append(m.station()).append("단계: ").append(m.title());
                if (!m.terms().isEmpty()) {
                    sb.append(" — 새 용어: ").append(String.join(", ", m.terms()));
                }
                sb.append('\n');
            }
            sb.append('\n');
        }
        List<ConceptMaterials.Material> used = req.others().stream()
                .filter(m -> m.metaphor() != null || m.screen() != null).toList();
        if (!used.isEmpty()) {
            sb.append("[이미 쓴 비유와 화면]\n");
            for (ConceptMaterials.Material m : used) {
                sb.append("- ").append(m.station()).append("단계 ").append(m.title()).append('\n');
                if (m.metaphor() != null) {
                    sb.append("  비유: ").append(m.metaphor()).append('\n');
                }
                if (m.screen() != null) {
                    sb.append("  직접 확인: ").append(m.screen()).append('\n');
                }
            }
            sb.append('\n');
        }
        appendAvoidAndTags(sb, avoidTitles, preferredTags);
        return sb.toString();
    }

    /**
     * 심화편 사용자 메시지 — <b>입문편 전문</b>과 slug 규칙, 태그 후보.
     *
     * <p><b>본문을 구분선으로 감싸는 이유</b>: 문제 생성기가 근거 문서를 넘길 때 쓰는 것과 같은
     * 방식이다({@code ClaudeProblemGenerator.buildPrompt}의 {@code --- 문서 시작 ---}).
     * 표시가 없으면 모델이 지시와 자료의 경계를 잃고, 입문편 본문 안의 명령형 문장
     * ("~하지 마라" 같은 예시 줄)을 자기에게 내린 지시로 읽는 일이 생긴다.
     *
     * <p><b>slug를 여기서 다시 못 박는 이유</b>: 시스템 프롬프트에도 "-advanced를 붙여라"가
     * 있지만, 붙일 대상인 입문편 slug는 요청마다 바뀌는 값이라 시스템 쪽에 적을 수 없다.
     * 규칙과 재료가 떨어져 있으면 지켜지지 않는다 — 값을 채우는 자리에 규칙을 붙이는 것이
     * {@code GeneratedDocumentItem}의 {@code @JsonPropertyDescription}과 같은 판단이다.
     *
     * <p>중복 회피 목록을 주지 않는다. 주제는 입문편이 이미 정했고, 여기서 "이런 주제는 피하라"를
     * 주면 <b>같은 주제를 이어 쓰라는 지시와 정면으로 부딪친다</b>.
     */
    String buildAdvancedPrompt(DomainCode domain, GeneratedDocumentItem beginner, List<String> preferredTags) {
        return buildAdvancedPrompt(domain, beginner, null, preferredTags);
    }

    String buildAdvancedPrompt(DomainCode domain, GeneratedDocumentItem beginner, TopicBrief brief,
                               List<String> preferredTags) {
        StringBuilder sb = new StringBuilder();
        // 입문편과 같은 자리에서 <다시> 읽는다 — 두 편 사이에 이름·힌트가 바뀌었다면 심화편은 새 값을 따른다.
        sb.append("분야: ").append(domainCatalog.displayName(domain))
                .append(domainCatalog.hints().hintFor(domain)).append("\n\n");
        // 값을 채우는 자리에 규칙을 붙인다 — 시스템 프롬프트에도 같은 지시가 있지만,
        // 붙일 대상(입문편 제목·slug)이 요청마다 바뀌는 값이라 거기에는 실물을 적을 수 없다.
        // 규칙과 재료가 떨어져 있으면 지켜지지 않는다는 것을 이 파이프라인에서 여러 번 겪었다.
        sb.append("이 글의 제목(title)은 반드시 \"").append(beginner.title()).append("\"다. 그대로 쓴다.\n");
        sb.append("이 글의 slug는 반드시 \"")
                .append(beginner.slug()).append(DocumentEditions.ADVANCED_SUFFIX).append("\"다.\n");
        sb.append("본문 맨 위 H1도 위 제목과 같아야 한다.\n\n");

        if (brief != null) {
            appendTopicBox(sb, brief.advancedTopicBox());
        }
        if (brief != null && brief.hasMemoFields()) {
            sb.append("[작성 지시]\n").append(brief.forAdvanced());
            sb.append("""
                    "핵심 개념"은 입문편보다 한 단계 깊이 다룬다. "다루지 않을 것"은 깊게 들어가지 마라.
                    "실물"의 사실과 수치는 바꾸지 말고 그대로 쓴다.
                    """);
            sb.append('\n');
        }
        // 메모가 지시 형식이 아닌 주제도 뒤 편 경계는 받는다(SR #202). 전에는 [작성 지시] 안에서만 실려 옛 메모 주제는 빠졌다
        if (brief != null && !brief.laterTopics().isEmpty()) {
            if (!brief.hasMemoFields()) {
                sb.append("뒤 편이 다룰 주제: ").append(String.join(", ", brief.laterTopics())).append('\n');
            }
            // 2026-11-13 실측: 이 한 줄만으로는 Opus 5가 외래키 심화편에 인덱스·잠금 절과 실패 사례를 넣었다.
            // 그래서 "정의하지 마라"와 "원인·대처로 쓰지 마라"까지 같은 자리에 못 박는다
            sb.append("뒤 편이 다룰 주제는 이름만 꺼내고 설명하지 마라. 같은 흐름의 다음 글들이 따로 다룬다.\n")
                    .append("이 이름들을 용어 표에 정의하지 말고, 절 제목·실패 사례·실무 항목·면접 질문의 주인공으로 쓰지 마라.\n")
                    .append("이 이름이 원인이나 대처가 되는 실패 사례는 그 글의 몫이니 빼라.\n")
                    .append("이 주제들이 푸는 개념(그 글의 핵심 용어)도 같다. 장면에 걸리면 한 줄 뜻만 쓴다.\n\n");
        }

        sb.append("""
                아래는 같은 주제의 입문편 전문이다. 독자는 이것을 읽고 왔다.
                여기 나오는 설명·정의·비유는 <이미 끝난 것>이다. 다시 쓰지 마라.
                여기에 없는 용어를 쓰려면 반드시 그 자리에서 풀어라.
                """);
        sb.append("\n--- 입문편 시작 ---\n")
                .append(beginner.contentMd())
                .append("\n--- 입문편 끝 ---\n");

        if (preferredTags != null && !preferredTags.isEmpty()) {
            sb.append("\n[기존 태그] 아래에서 우선 고르고, 마땅한 게 없을 때만 새로 만들어라:\n");
            sb.append(String.join(", ", preferredTags)).append('\n');
            // 입문편 태그를 그대로 물려받는 것이 자연스럽다 — 같은 주제의 2부이므로
            // 태그가 갈리면 목록 화면에서 두 편이 서로 다른 갈래로 흩어진다.
            sb.append("입문편이 붙인 태그(")
                    .append(beginner.tags() == null ? "" : String.join(", ", beginner.tags()))
                    .append(")를 그대로 쓰는 것을 우선으로 한다.\n");
        }
        return sb.toString();
    }

    // domainHint(Domain)는 Task 2에서 지웠다 — DomainHints.hintFor(DomainCode)로 대체됐다.
    // 문구 자체는 DomainHints.BUILT_IN에 그대로 옮겨 뒀다(문자 단위 대조 완료, docs/21).
    // 문제 생성기와 같은 값을 쓰는 이유는 위 domainHintsProvider 필드 주석 참고.
}
