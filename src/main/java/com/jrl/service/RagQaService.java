package com.jrl.service;

import java.util.List;
import java.util.Map;

public interface RagQaService {

    String ask(String question);

    String askWithTenant(String question, String organId);
}