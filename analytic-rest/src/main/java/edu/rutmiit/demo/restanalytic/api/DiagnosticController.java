package edu.rutmiit.demo.restanalytic.api;

import edu.rutmiit.demo.restanalytic.service.DiagnosticMode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/admin")
@ConditionalOnProperty(name = "app.diagnostics.enabled", havingValue = "true")
public class DiagnosticController {
    private final DiagnosticMode diagnostics;

    public DiagnosticController(DiagnosticMode diagnostics) {
        this.diagnostics = diagnostics;
    }

    @PutMapping("/failure-mode")
    @PreAuthorize("hasRole('OPERATOR')")
    public DiagnosticMode.Setting changeMode(@RequestParam DiagnosticMode.Mode mode,
                                            @RequestParam(defaultValue = "90") int seconds) {
        return diagnostics.change(mode, seconds);
    }

    @GetMapping("/failure-mode")
    @PreAuthorize("hasRole('OPERATOR')")
    public DiagnosticMode.Setting currentMode() {
        return diagnostics.current();
    }

}
