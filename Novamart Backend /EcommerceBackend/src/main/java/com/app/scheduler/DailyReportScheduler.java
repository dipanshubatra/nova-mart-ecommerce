package com.app.scheduler;

import com.app.modules.email.service.EmailService;
import com.app.modules.order.repository.OrderRepo;
import com.app.modules.user.repository.UserRepo;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Component
@Transactional
public class DailyReportScheduler {

    private static final Logger log = LoggerFactory.getLogger(DailyReportScheduler.class);

    private final OrderRepo orderRepo;
    private final UserRepo userRepo;
    private final EmailService emailService;

    public DailyReportScheduler(OrderRepo orderRepo, UserRepo userRepo, EmailService emailService) {
        this.orderRepo = orderRepo;
        this.userRepo = userRepo;
        this.emailService = emailService;
    }

    // Runs daily at 9:00 AM to send previous day's report to admin
    @Scheduled(cron = "0 0 9 * * *")
    public void sendDailyReport() {
        try {
            // Calculate date range for yesterday (from start of yesterday to start of today)
            LocalDateTime from = LocalDate.now().minusDays(1).atStartOfDay();
            LocalDateTime to   = LocalDate.now().atStartOfDay();

            log.info("Daily report scheduler triggered for date={}", from.toLocalDate());

            double revenue       = orderRepo.getTotalRevenue(from, to);
            long totalOrders     = orderRepo.countByOrderDateBetween(from, to);
            long newUsers        = userRepo.countByCreatedAtBetween(from, to);
            long cancelledOrders = orderRepo.countCancelledOrders(from, to);

            emailService.sendDailyReportEmail(revenue, totalOrders, newUsers, cancelledOrders, from.toLocalDate());

            log.info("Daily report sent: revenue={} orders={} newUsers={} cancelled={}", revenue, totalOrders, newUsers, cancelledOrders);
        } catch (Exception e) {
            log.error("Daily report scheduler failed: {}", e.getMessage(), e);
        }
    }
}