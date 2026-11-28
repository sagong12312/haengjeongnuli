package egovframework.haengjeongnuli.reg;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import egovframework.haengjeongnuli.cmm.notification.NotificationService;

/** 평일 아침, 대장 기한이 지났거나 3일 안에 오는 담당자에게 알림 (app.reg.morning-cron, "-" 이면 끔) */
@Component
public class RegReminder {

    private final RegService reg;
    private final NotificationService notifications;

    public RegReminder(RegService reg, NotificationService notifications) {
        this.reg = reg;
        this.notifications = notifications;
    }

    @Scheduled(cron = "${app.reg.morning-cron:0 45 8 * * MON-FRI}")
    public void run() {
        reg.remind((owner, msg) -> notifications.notify(owner, msg, "/reg/calendar"));
    }
}
