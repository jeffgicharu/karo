package com.jeffgicharu.karo.events;

/**
 * A guardian to tell about a student's account.
 *
 * @param name the guardian's name, for the greeting
 * @param phone in 2547XXXXXXXX form
 * @param language {@code en} or {@code sw}: the language the guardian wants messages in
 */
public record GuardianContact(String name, String phone, String language) {}
