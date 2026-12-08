package org.opensourcepingpong.competition;

import java.util.UUID;
import org.opensourcepingpong.auth.AuthPrincipal;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
class ExamResultExportController {
    private final ExamResultExport export;
    ExamResultExportController(ExamResultExport export) { this.export = export; }

    @GetMapping("/api/v1/admin/competitions/{id}/exam-results")
    ResponseEntity<byte[]> get(@AuthenticationPrincipal AuthPrincipal operator, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"exam-results.xlsx\"")
            .body(export.file(operator.userId(),id));
    }
}
