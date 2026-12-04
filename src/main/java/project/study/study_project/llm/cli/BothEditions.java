package project.study.study_project.llm.cli;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * 입문편·심화편 호출을 동시에 보낸다. 배치 호출 하나가 최대 45분을 기다리므로, 차례로 보내면
 * 순차 단계가 늘어 job 제한(300분)에 가까워진다(설계 2026-11-18 "시간 제한").
 */
final class BothEditions {

    record Pair<T>(T beginner, T advanced) {
    }

    /** 개념편까지 세 편(설계 2026-12-03). 없는 편은 {@code null} */
    record Three<T>(T concept, T beginner, T advanced) {
    }

    /**
     * 있는 편만 동시에 돌린다. 개념편만 만든 날은 입문편이 없다.
     *
     * @throws RuntimeException 한쪽이 던진 예외를 그대로 다시 던진다
     */
    static <T> Three<T> runThree(Supplier<T> concept, Supplier<T> beginner, Supplier<T> advanced) {
        List<Supplier<T>> jobs = java.util.Arrays.asList(concept, beginner, advanced);
        long count = jobs.stream().filter(java.util.Objects::nonNull).count();
        if (count <= 1) {
            return new Three<>(concept == null ? null : concept.get(),
                    beginner == null ? null : beginner.get(), advanced == null ? null : advanced.get());
        }
        ExecutorService pool = Executors.newFixedThreadPool((int) count);
        try {
            List<CompletableFuture<T>> futures = jobs.stream()
                    .map(j -> j == null ? CompletableFuture.<T>completedFuture(null) : CompletableFuture.supplyAsync(j, pool))
                    .toList();
            return new Three<>(futures.get(0).join(), futures.get(1).join(), futures.get(2).join());
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw e;
        } finally {
            pool.shutdown();
        }
    }

    private BothEditions() {
    }

    /**
     * @param advanced 심화편이 없는 날은 {@code null}. 그때는 입문편만 돌린다
     * @throws RuntimeException 한쪽이 던진 예외를 그대로 다시 던진다
     */
    static <T> Pair<T> run(Supplier<T> beginner, Supplier<T> advanced) {
        if (advanced == null) {
            return new Pair<>(beginner.get(), null);
        }
        // 공용 풀은 데몬 스레드라 배치 main이 먼저 끝나면 일이 잘린다. 직접 만들고 닫는다
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<T> b = CompletableFuture.supplyAsync(beginner, pool);
            CompletableFuture<T> a = CompletableFuture.supplyAsync(advanced, pool);
            return new Pair<>(b.join(), a.join());
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw e;
        } finally {
            pool.shutdown();
        }
    }
}
