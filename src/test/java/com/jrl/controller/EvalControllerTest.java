package com.jrl.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.jrl.common.Result;
import com.jrl.eval.EvalCase;
import com.jrl.eval.EvalService;
import com.jrl.feedback.FeedbackRecord;
import com.jrl.feedback.FeedbackService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class EvalControllerTest {

    @Mock
    private EvalService evalService;

    @Mock
    private FeedbackService feedbackService;

    private EvalController controller;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        controller = new EvalController(evalService, feedbackService);
    }

    @Test
    @DisplayName("差评反馈转为评测候选题，忽略好评与空问题")
    void candidatesFromNegativeFeedback() {
        FeedbackRecord down1 = new FeedbackRecord();
        down1.setRating("down");
        down1.setQuestion("月季叶子为什么会发黄");
        FeedbackRecord up = new FeedbackRecord();
        up.setRating("up");
        up.setQuestion("好评问题");
        FeedbackRecord down2 = new FeedbackRecord();
        down2.setRating("down");
        down2.setQuestion("  ");
        when(feedbackService.list(20)).thenReturn(List.of(down1, up, down2));

        Result<List<EvalCase>> result = controller.candidates(20);
        assertEquals(200, result.getCode());
        assertEquals(1, result.getData().size());
        assertEquals("月季叶子为什么会发黄", result.getData().get(0).getQuestion());
        assertNull(result.getData().get(0).getExpectKeyword());
    }
}
