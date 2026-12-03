package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.zhixunyun.annotation.RequireRole;
import com.zhixunyun.result.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@ConditionalOnProperty(prefix="zhixunyun.ai.gateway",name="enabled",havingValue="true")
@RequestMapping("/api/ai/conversations")
public class AiConversationController {
    private final AiConversationService service;
    public AiConversationController(AiConversationService service) {this.service=service;}
    public record Question(@NotBlank @Size(max=2000) String message) { }
    @ModelAttribute public void noCache(jakarta.servlet.http.HttpServletResponse response) {response.setHeader("Cache-Control","no-store");}
    @PostMapping @RequireRole({"ADMIN","INSPECTOR","MAINTAINER"})
    public Result<AiConversationService.Conversation> create(){return Result.success(service.create());}
    @GetMapping @RequireRole({"ADMIN","INSPECTOR","MAINTAINER"})
    public Result<List<Map<String,String>>> list(){return Result.success(service.list());}
    @GetMapping("/{id}") @RequireRole({"ADMIN","INSPECTOR","MAINTAINER"})
    public Result<AiConversationService.Conversation> get(@PathVariable String id){return Result.success(service.get(id));}
    @PostMapping("/{id}/messages") @RequireRole({"ADMIN","INSPECTOR","MAINTAINER"})
    public Result<JsonNode> ask(@PathVariable String id,@Valid @RequestBody Question question){return Result.success(service.ask(id,question.message()));}
    @DeleteMapping("/{id}") @RequireRole({"ADMIN","INSPECTOR","MAINTAINER"})
    public Result<Void> delete(@PathVariable String id){service.delete(id);return Result.success();}
}
