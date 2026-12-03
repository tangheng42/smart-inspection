package com.zhixunyun.service;

import com.zhixunyun.enumeration.FileBizType;
import com.zhixunyun.vo.FileUploadVO;
import org.springframework.web.multipart.MultipartFile;

/**
 * 上传业务图片并登记文件归属，供后续巡检或维修附件引用。
 */
public interface FileService {
    /**
     * 上传非空且不超过 10 MiB 的 JPEG、PNG 或 WebP 图片，以文件头识别格式。
     * 业务类型不能为空；上传成功仅登记文件，附件关系由后续业务提交建立。
     * @return 已登记文件的对象键、引用地址、名称、类型和字节数
     */
    FileUploadVO uploadImage(MultipartFile file, FileBizType bizType);
}
