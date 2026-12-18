package com.voidkey.backend.form;

public class FormNotAcceptingResponsesException extends RuntimeException {
    public FormNotAcceptingResponsesException(Long formId) {
        super("This form isn't published yet, so it can't take answers. Ask the form's owner to publish it.");
    }
}
