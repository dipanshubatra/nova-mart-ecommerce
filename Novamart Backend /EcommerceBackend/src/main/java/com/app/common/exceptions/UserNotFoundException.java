package com.app.common.exceptions;

public class UserNotFoundException extends Exception {
	
	private static final long serialVersionUID = 1L;
	
	public UserNotFoundException() {}
	
	public UserNotFoundException(String message) {
		super(message);
	}
	
}
