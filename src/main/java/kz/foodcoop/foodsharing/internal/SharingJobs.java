package kz.foodcoop.foodsharing.internal;

import lombok.RequiredArgsConstructor;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** FR-25: a reservation that was not collected in time. */
@RequiredArgsConstructor
class ReservationExpiryJob implements Job {
    private final SharingService sharing;

    @Override
    public void execute(JobExecutionContext c) { sharing.onReservationExpiry(c.getMergedJobDataMap().getLong("id")); }
}

/** FR-24: the pick-up window has ended. */
@RequiredArgsConstructor
class ListingEndJob implements Job {
    private final SharingService sharing;

    @Override
    public void execute(JobExecutionContext c) { sharing.onListingEnd(c.getMergedJobDataMap().getLong("id")); }
}
