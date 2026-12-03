package com.zhixunyun.controller;

import com.zhixunyun.annotation.RequireRole;
import com.zhixunyun.enumeration.FileBizType;
import com.zhixunyun.result.Result;
import com.zhixunyun.service.FileAccessService;
import com.zhixunyun.service.FileService;
import com.zhixunyun.vo.FileUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;


@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final FileAccessService fileAccessService;

    @GetMapping("/content")
    @RequireRole({"ADMIN", "INSPECTOR", "MAINTAINER"})
    public ResponseEntity<byte[]> content(@RequestParam String url) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition", "attachment; filename=inspection-image")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(fileAccessService.read(url));
    }


    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireRole({"ADMIN", "INSPECTOR", "MAINTAINER"})
    public Result<FileUploadVO> uploadImage(
            @RequestPart("file") MultipartFile file,
            @RequestParam FileBizType bizType) {
        return Result.success(fileService.uploadImage(file, bizType));
    }
}
