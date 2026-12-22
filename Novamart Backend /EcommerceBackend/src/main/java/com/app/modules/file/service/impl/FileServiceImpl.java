package com.app.modules.file.service.impl;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.UUID;

import com.app.modules.file.service.FileService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.app.common.exceptions.APIException;
import com.app.common.exceptions.ResourceNotFoundException;

@Service
public class FileServiceImpl implements FileService {

	private static final Logger log = LoggerFactory.getLogger(FileServiceImpl.class);

	@Override
	public String uploadImage(String path, MultipartFile file) throws IOException {
		
		String originalFileName = file.getOriginalFilename();
		String randomId = UUID.randomUUID().toString();
		String fileName = randomId.concat(originalFileName.substring(originalFileName.lastIndexOf('.')));
		String filePath = path + File.separator + fileName;
		
		File folder = new File(path);
		if(!folder.exists()) {
			folder.mkdir();
		}
		
		try {
			Files.copy(file.getInputStream(), Paths.get(filePath));
			log.info("Image uploaded: fileName={} path={}", fileName, filePath);
		} catch (IOException e) {
			log.error("Image upload failed: fileName={} error={}", fileName, e.getMessage());
			throw new APIException("Failed to upload image: " + fileName);
		}
		
		return fileName;
	}

	@Override
	public InputStream getResource(String path, String fileName) {
		String filePath = path + File.separator + fileName;
		
		try {
			InputStream inputStream = new FileInputStream(filePath);
			return inputStream;
		} catch (FileNotFoundException e) {
			log.error("File not found: path={}", filePath);
			throw new ResourceNotFoundException("File", "fileName", fileName);
		}
	}

}
