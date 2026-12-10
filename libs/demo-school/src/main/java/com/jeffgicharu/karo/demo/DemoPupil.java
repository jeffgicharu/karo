package com.jeffgicharu.karo.demo;

import java.util.List;

/**
 * One child at the demo school and the guardian who pays for them. Every name and phone number is invented.
 *
 * @param phone the guardian's phone as a parent would type it, such as 0700000103
 * @param language {@code en} or {@code sw}, for text messages
 * @param options the optional fee items the child takes: {@code LUNCH}, {@code TRANSPORT}
 */
public record DemoPupil(
        String admission,
        String name,
        String className,
        String stream,
        String guardian,
        String phone,
        String relationship,
        String language,
        List<String> options) {

    public String firstName() {
        return name.split(" ")[0];
    }

    public int grade() {
        return Integer.parseInt(className.replace("Grade ", ""));
    }

    /** The guardian's phone in the 2547XXXXXXXX form providers use. */
    public String internationalPhone() {
        return "254" + phone.substring(1);
    }
}
