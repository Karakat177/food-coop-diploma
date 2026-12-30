package kz.foodcoop.shared;

import lombok.RequiredArgsConstructor;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDataMap;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.TriggerBuilder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Date;

/**
 * Schedules a job for an exact time. Jobs are rows in PostgreSQL written in the caller's transaction:
 * they survive a restart and disappear if the transaction is rolled back (AD-6).
 */
@Component
@RequiredArgsConstructor
public class Jobs {
    private final Scheduler scheduler;

    public void runAt(Class<? extends Job> job, long id, Instant when) {
        try {
            var detail = JobBuilder.newJob(job).withIdentity(String.valueOf(id), job.getSimpleName())
                    .usingJobData(new JobDataMap(java.util.Map.of("id", id))).requestRecovery().build();
            scheduler.scheduleJob(detail, TriggerBuilder.newTrigger().startAt(Date.from(when)).build());
        } catch (SchedulerException e) {
            throw new IllegalStateException("Cannot schedule " + job.getSimpleName(), e);
        }
    }
}
