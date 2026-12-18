package com.jingjia.server.availability.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.InputValues;
import com.jingjia.server.web.ListInputs;
import com.jingjia.server.web.UtcTimes;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ScheduleService {

    private final ScheduleMapper mapper;
    private final AdminAccess access;
    private final CommandExecutor commands;

    public ScheduleService(ScheduleMapper mapper, AdminAccess access, CommandExecutor commands) {
        this.mapper = mapper;
        this.access = access;
        this.commands = commands;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CleanerListResult list(long actor, MultiValueMap<String, String> query) {
        access.require(actor);
        ListInputs q = ListInputs.parse(query);
        List<CleanerView> items = mapper.list(q.enabled(), q.pageSize(), q.offset()).stream()
                .map(ScheduleService::cleanerView)
                .toList();
        return new CleanerListResult(items, q.page(), q.pageSize(), mapper.count(q.enabled()));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CleanerWindowsResult get(long actor, String pathId, MultiValueMap<String, String> query) {
        access.require(actor);
        long cleanerId = InputValues.id(pathId, "cleanerId");
        for (var entry : query.entrySet()) {
            String name = entry.getKey();
            if (!Set.of("rangeStart", "rangeEnd").contains(name) || entry.getValue().size() != 1) {
                throw ApiException.invalid(FieldErrors.notAllowed(
                        "/" + name, "未知或重复参数"));
            }
        }
        WindowInputs.Range range = WindowInputs.range(
                query.getFirst("rangeStart"), query.getFirst("rangeEnd"));
        ScheduleRow row = required(mapper.find(cleanerId));
        List<WindowView> windows = all(cleanerId).stream()
                .filter(w -> w.start().isBefore(range.end()) && w.end().isAfter(range.start()))
                .map(w -> new WindowInputs.Window(
                        w.start().isBefore(range.start()) ? range.start() : w.start(),
                        w.end().isAfter(range.end()) ? range.end() : w.end()))
                .map(WindowInputs.Window::view)
                .toList();
        return new CleanerWindowsResult(
                String.valueOf(cleanerId),
                range.from().toString(),
                range.to().toString(),
                String.valueOf(row.getScheduleVersion()),
                windows);
    }

    public CommandResult replace(long actor, String pathId, JsonNode body, String key, String requestId) {
        access.require(actor);
        long cleanerId = InputValues.id(pathId, "cleanerId");
        WindowInputs.Replacement input = WindowInputs.replacement(body);
        required(mapper.find(cleanerId));

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("rangeStart", input.range().from().toString());
        digestBody.put("rangeEnd", input.range().to().toString());
        digestBody.put("expectedScheduleVersion", String.valueOf(input.version()));
        digestBody.put("windows", input.windows().stream().map(WindowInputs.Window::view).toList());

        return commands.execute(
                CommandSpec.of("replaceCleanerWindows", "PUT", "/api/v1/admin/cleaners/" + cleanerId),
                key,
                digestBody,
                requestId,
                () -> applyReplace(actor, cleanerId, input),
                this::isVisible);
    }

    private CommandOutcome<CleanerWindowsReplaceResult> applyReplace(long actor, long cleanerId,
                                                                    WindowInputs.Replacement input) {
        access.require(actor);
        ScheduleRow row = required(mapper.lock(cleanerId));
        if (row.getScheduleVersion() == null || row.getScheduleVersion() != input.version()) {
            throw ApiException.of(ErrorCode.RESOURCE_VERSION_CONFLICT)
                    .field(FieldErrors.versionMismatch("/expectedScheduleVersion", "排期版本不一致"));
        }
        if (row.getScheduleVersion() == Integer.MAX_VALUE) {
            throw new IllegalStateException("排期版本已耗尽，需要人工处理");
        }

        List<WindowInputs.Window> changed = new ArrayList<>(input.windows());
        List<WindowInputs.Window> resulting = new ArrayList<>();
        for (WindowInputs.Window old : all(cleanerId)) {
            if (!old.start().isBefore(input.range().end()) || !old.end().isAfter(input.range().start())) {
                resulting.add(old);
                continue;
            }
            // 跨区间边界的旧窗口只替换区间内部分，区间外两侧保留
            if (old.start().isBefore(input.range().start())) {
                changed.add(new WindowInputs.Window(old.start(), input.range().start()));
            }
            if (old.end().isAfter(input.range().end())) {
                changed.add(new WindowInputs.Window(input.range().end(), old.end()));
            }
        }
        changed.sort(Comparator.comparing(WindowInputs.Window::start).thenComparing(WindowInputs.Window::end));
        resulting.addAll(changed);
        for (var reservation : mapper.reservations(cleanerId)) {
            boolean covered = resulting.stream().anyMatch(w -> w.covers(
                    reservation.getOccupiedStart(), reservation.getEffectiveEnd()));
            if (!covered) {
                throw ApiException.of(ErrorCode.WORK_WINDOW_CONFLICT);
            }
        }

        LocalDateTime now = UtcTimes.nowUtc();
        mapper.removeRange(cleanerId, input.range().start(), input.range().end());
        for (WindowInputs.Window window : changed) {
            mapper.insert(cleanerId, window.start(), window.end(), now);
        }
        if (mapper.advance(cleanerId, input.version(), now) != 1) {
            throw new IllegalStateException("排期写入影响行数异常");
        }
        return CommandOutcome.ok(new CleanerWindowsReplaceResult(
                String.valueOf(cleanerId),
                input.range().from().toString(),
                input.range().to().toString(),
                String.valueOf(input.version() + 1),
                input.windows().stream().map(WindowInputs.Window::view).toList(),
                UtcTimes.format(now)), String.valueOf(cleanerId));
    }

    private List<WindowInputs.Window> all(long cleanerId) {
        return mapper.windows(cleanerId).stream()
                .map(w -> new WindowInputs.Window(w.getWindowStart(), w.getWindowEnd()))
                .toList();
    }

    private static ScheduleRow required(ScheduleRow row) {
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return row;
    }

    private static CleanerView cleanerView(ScheduleRow row) {
        return new CleanerView(
                String.valueOf(row.getCleanerId()),
                row.getDisplayName(),
                row.isEnabled(),
                row.getQualificationStatus(),
                row.getHealthCertValidUntil() == null ? null : row.getHealthCertValidUntil().toString(),
                String.valueOf(row.getScheduleVersion()));
    }

    private boolean isVisible(long actor, String resource) {
        access.require(actor);
        if (resource == null) {
            return false;
        }
        try {
            return mapper.find(Long.parseLong(resource)) != null;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
