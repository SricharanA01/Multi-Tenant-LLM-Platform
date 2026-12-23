package com.portfolio.llm;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class Api {
    private final Auth auth;
    private final Usage usage;
    private final Inference inference;
    public Api(Auth auth, Usage usage, Inference inference) {
        this.auth=auth; this.usage=usage; this.inference=inference;
    }

    public record Request(@NotBlank @Size(max=8000) String prompt) {}
    @GetMapping("/me")
    public Auth.Principal me(@RequestHeader(value="Authorization",required=false) String token) {
        return auth.authenticate(token);
    }
    @GetMapping("/stats")
    public Usage.Stats stats(@RequestHeader(value="Authorization",required=false) String token) {
        return usage.stats(auth.authenticate(token));
    }
    @GetMapping("/history")
    public List<Usage.History> history(@RequestHeader(value="Authorization",required=false) String token) {
        return usage.history(auth.authenticate(token));
    }
    @PostMapping("/infer")
    public Inference.Result infer(@RequestHeader(value="Authorization",required=false) String token,
                                  @Valid @RequestBody Request request) {
        return inference.run(auth.authenticate(token),request.prompt());
    }
}
