package com.tomato.live.support.application;

import com.tomato.live.support.api.DelayClassification;
import com.tomato.live.support.api.SupportOrderData;

public interface SupportAnswerGenerator {

    String generate(String question, SupportOrderData order, DelayClassification delay) throws Exception;
}