/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support.task;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.ThreadPool;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.core.support.distributed.DistributedJobLock;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 任务执行调度/管理
 *
 * @author devezhao
 * @see org.springframework.core.task.SyncTaskExecutor
 * @see org.springframework.core.task.AsyncTaskExecutor
 * @since 09/29/2018
 */
@Slf4j
@Component
public class TaskExecutors extends DistributedJobLock {

    // CPU*2
    private static final int MAX_TASKS_NUMBER = Integer.max(Runtime.getRuntime().availableProcessors() / 2, 2);

    // 线程池
    private static final ExecutorService EXEC = new ThreadPoolExecutor(
            MAX_TASKS_NUMBER, Integer.MAX_VALUE, 60L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());

    // 异步任务
    private static final Map<String, HeavyTask<?>> ASYNC_TASKS = new ConcurrentHashMap<>();

    // 队列执行
    private static final ExecutorService SINGLE_QUEUE = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());

    // 智能体协作：并行执行子智能体，与通用任务池隔离，避免长时间模型调用挤占后台任务
    // 固定线程数 + 有界队列，队列满时直接拒绝，避免无限排队拖垮内存与父请求
    private static final int DELEGATE_POOL_SIZE = 4;
    private static final int DELEGATE_QUEUE_SIZE = 64;
    private static final ThreadPoolExecutor DELEGATE_EXEC = new ThreadPoolExecutor(
            DELEGATE_POOL_SIZE, DELEGATE_POOL_SIZE, 0L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(DELEGATE_QUEUE_SIZE),
            new ThreadPoolExecutor.AbortPolicy());

    // 延迟执行
    private static final ScheduledExecutorService SCHEDULED41 = Executors.newScheduledThreadPool(MAX_TASKS_NUMBER);
    // 延迟执行/可覆盖
    private static final ConcurrentHashMap<String, ScheduledFuture<?>> SCHEDULED_CANCELS43 = new ConcurrentHashMap<>();

    /**
     * 异步执行（提交给任务调度）
     *
     * @param task
     * @param execUser 执行用户。因为是在线程中执行，所以必须指定
     * @return 任务 ID，可通过任务ID获取任务对象，或取消任务
     */
    public static String submit(HeavyTask<?> task, ID execUser) {
        String taskid = task.getClass().getSimpleName() + "-" + CodecUtils.randomCode(20);
        task.setUser(execUser);
        EXEC.execute(task);
        ASYNC_TASKS.put(taskid, task);
        return taskid;
    }

    /**
     * 取消执行
     *
     * @param taskid
     */
    public static boolean cancel(String taskid) {
        HeavyTask<?> task = ASYNC_TASKS.get(taskid);
        if (task == null) {
            log.warn("No task found : {}", taskid);
            return false;
        }

        task.setInterruptState();

        boolean interrupted = false;
        for (int i = 1; i <= 4; i++) {
            ThreadPool.waitFor(i * 500);

            if (task.isInterruptState()) {
                interrupted = true;
                break;
            }
        }
        return interrupted;
    }

    /**
     * 获取任务
     *
     * @param taskid
     * @return
     */
    public static HeavyTask<?> get(String taskid) {
        return ASYNC_TASKS.get(taskid);
    }

    /**
     * 同步执行
     *
     * @param task
     */
    public static void run(HeavyTask<?> task) {
        task.run();
    }

    /**
     * 排队执行（单线程）
     *
     * @param command
     */
    public static void queue(Runnable command) {
        SINGLE_QUEUE.execute(command);
    }

    /**
     * 超时功能的执行
     *
     * @param task
     * @param timeoutInMs
     * @param <T>
     * @return
     */
    public static <T> T invoke(Callable<T> task, int timeoutInMs) {
        Future<T> future = EXEC.submit(task);
        try {
            return future.get(timeoutInMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.error("Invoke method timeout : {}",
                    StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        }
        return null;
    }

    /**
     * 并行提交多个任务（紧凑型任务，如智能体协作），返回与入参顺序一致的 Future
     *
     * @param tasks
     * @return
     */
    public static <T> List<Future<T>> submitAll(List<Callable<T>> tasks) {
        // 先做容量预检，避免部分任务已提交、部分被拒绝后出现结果缺失
        int free = DELEGATE_EXEC.getMaximumPoolSize() - DELEGATE_EXEC.getActiveCount()
                + DELEGATE_EXEC.getQueue().remainingCapacity();
        if (free < tasks.size()) {
            throw new RejectedExecutionException("Delegate queue is full");
        }

        List<Future<T>> futures = new ArrayList<>(tasks.size());
        for (Callable<T> task : tasks) {
            futures.add(DELEGATE_EXEC.submit(task));
        }
        return futures;
    }

    /**
     * 延迟执行
     *
     * @param command
     * @param delayInMs
     * @see com.rebuild.core.service.TransactionManual#registerAfterCommit(Runnable)
     */
    public static void schedule(Runnable command, int delayInMs) {
        SCHEDULED41.schedule(() -> {
            // 包住以便异常被吞掉/中断
            try {
                command.run();
            } catch (Throwable ex) {
                log.error("Command run failed", ex);
            }
        }, delayInMs, TimeUnit.MILLISECONDS);
    }

    /**
     * 延迟执行
     *
     * @param command
     * @param delayInMs
     * @param keyCancel
     * @see com.rebuild.core.service.TransactionManual#registerAfterCommit(Runnable)
     */
    public static void schedule(Runnable command, int delayInMs, String keyCancel) {
        ScheduledFuture<?> newFuture = SCHEDULED41.schedule(() -> {
            // 包住以便异常被吞掉/中断
            try {
                command.run();
            } catch (Throwable ex) {
                log.error("Command run failed : {}", keyCancel, ex);
            } finally {
                SCHEDULED_CANCELS43.remove(keyCancel);
            }
        }, delayInMs, TimeUnit.MILLISECONDS);

        ScheduledFuture<?> old = SCHEDULED_CANCELS43.put(keyCancel, newFuture);
        if (old != null) {
            boolean cancelled = old.cancel(false);
            log.info("Cancel unexecuted task : {} ({})", keyCancel, cancelled);
        }
    }

    /**
     * @param command
     * @param delayInMs
     * @param periodInMs
     */
    public static void scheduleAtFixedRate(Runnable command, int delayInMs, int periodInMs) {
        SCHEDULED41.scheduleAtFixedRate(() -> {
            // 包住以便异常被吞掉/中断
            try {
                command.run();
            } catch (Throwable ex) {
                log.error("Command run failed", ex);
            }
        }, delayInMs, periodInMs, TimeUnit.MILLISECONDS);
    }

    /**
     * 停止任务执行器
     */
    public static void shutdown() {
        List<Runnable> t = EXEC.shutdownNow();
        if (!t.isEmpty()) {
            log.warn("{} task(s) were interrupted", t.size());
        }

        t = SINGLE_QUEUE.shutdownNow();
        if (!t.isEmpty()) {
            log.warn("{} command(s) were interrupted", t.size());
        }

        t = SCHEDULED41.shutdownNow();
        if (!t.isEmpty()) {
            log.warn("{} scheduled command(s) were interrupted", t.size());
        }

        t = DELEGATE_EXEC.shutdownNow();
        if (!t.isEmpty()) {
            log.warn("{} delegate task(s) were interrupted", t.size());
        }
    }

    // --

    @Scheduled(fixedRate = 300000, initialDelay = 300000)
    public void executeJob() {
        if (!tryLock()) return;

        if (!ASYNC_TASKS.isEmpty()) {
            int completed = 0;
            for (Map.Entry<String, HeavyTask<?>> e : ASYNC_TASKS.entrySet()) {
                HeavyTask<?> task = e.getValue();
                if (task.getCompletedTime() == null || !task.isCompleted()) {
                    continue;
                }

                long leftTime = (System.currentTimeMillis() - task.getCompletedTime().getTime()) / 1000;
                if (leftTime > 60 * 120) {
                    ASYNC_TASKS.remove(e.getKey());
                    log.info("HeavyTask clean-up : {}", e.getKey());
                }
                completed++;
            }
            log.info("{} task(s) in the queue. {} are completed (will clean-up later)", ASYNC_TASKS.size(), completed);
        }

        Queue<Runnable> queue = ((ThreadPoolExecutor) SINGLE_QUEUE).getQueue();
        if (!queue.isEmpty()) {
            log.info("{} command(s) in the single-queue", queue.size());
        }
    }
}
