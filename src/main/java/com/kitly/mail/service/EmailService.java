package com.kitly.mail.service;

import com.kitly.mail.model.Email;
import com.kitly.mail.repository.EmailRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Slf4j
public class EmailService {

    private final EmailRepository emailRepository;
    private final MailProviderChain providers;

    @Autowired
    public EmailService(EmailRepository emailRepository, MailProviderChain providers) {
        this.emailRepository = emailRepository;
        this.providers = providers;
    }

    public EmailService(EmailRepository emailRepository, MailProvider mailProvider) {
        this(emailRepository, MailProviderChain.of(mailProvider));
    }

    /**
     * Sends via the primary provider. If it certainly did not accept the email because it is unavailable or its
     * quota is used up, the same email is sent once via the fallback provider. Rejected recipients, invalid
     * requests and unclear outcomes never go to the fallback.
     */
    @Transactional
    public Email sendEmail(Email email) throws MailProviderException {
        email.setStatus(Email.EmailStatus.PENDING);
        email = emailRepository.save(email);

        MailProvider primary = providers.primary();
        try {
            return markSent(email, primary, primary.sendEmail(email), null);
        } catch (MailProviderException primaryError) {
            MailProvider fallback = providers.fallback();
            if (fallback == null || !primaryError.getReason().allowsFallback()) {
                throw markFailed(email, primary, primaryError, primaryError.getMessage());
            }

            log.warn("{} failed for email ID {} [{}], switching to fallback {}",
                    primary.getProviderName(), email.getId(), primaryError.getReason(), fallback.getProviderName());
            String primaryNote = primary.getProviderName() + " [" + primaryError.getReason() + "]: "
                    + primaryError.getMessage();
            try {
                return markSent(email, fallback, fallback.sendEmail(email),
                        "Sent via fallback " + fallback.getProviderName() + " after " + primaryNote);
            } catch (MailProviderException fallbackError) {
                throw markFailed(email, fallback, fallbackError, primaryNote + " | "
                        + fallback.getProviderName() + " [" + fallbackError.getReason() + "]: "
                        + fallbackError.getMessage());
            }
        }
    }

    private Email markSent(Email email, MailProvider provider, String externalId, String note) {
        email.setExternalId(externalId);
        email.setProvider(provider.getProviderName());
        email.setStatus(Email.EmailStatus.SENT);
        email.setSentAt(LocalDateTime.now());
        email.setErrorMessage(note);
        log.info("Email sent successfully via {}. ID: {}, External ID: {}",
                provider.getProviderName(), email.getId(), externalId);
        return emailRepository.save(email);
    }

    private MailProviderException markFailed(Email email, MailProvider provider, MailProviderException error,
                                             String message) {
        email.setStatus(error.getReason() == MailProviderException.Reason.OUTCOME_UNCLEAR
                ? Email.EmailStatus.UNCLEAR : Email.EmailStatus.FAILED);
        email.setProvider(provider.getProviderName());
        email.setErrorMessage(message);
        emailRepository.save(email);
        log.error("Email not confirmed as sent. ID: {}, status {}: {}", email.getId(), email.getStatus(), message);
        return error;
    }

    public Email getEmailById(Long id) {
        return emailRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Email not found with id: " + id));
    }

    public List<Email> getAllEmails() {
        return emailRepository.findAll();
    }

    public List<Email> getEmailsByStatus(Email.EmailStatus status) {
        return emailRepository.findByStatus(status);
    }

    public List<Email> getEmailsByRecipient(String toEmail) {
        return emailRepository.findByToEmail(toEmail);
    }
}
