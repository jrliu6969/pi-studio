package com.jrl.service;

public interface RagQaService {

    String ask(String question);

    String askWithTenant(String question, String organId);
}
