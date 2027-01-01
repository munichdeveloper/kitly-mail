package com.kitly.mail.service;

import com.kitly.mail.model.Email;
import com.kitly.mail.repository.EmailRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock
    private EmailRepository emailRepository;

    @Mock
    private MailProvider mailProvider;

    private EmailService emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(emailRepository, mailProvider);
    }

    @Test
    void fallsBackWhenPrimaryIsOutOfQuota() throws MailProviderException {
        MailProvider brevo = mock(MailProvider.class);
        when(mailProvider.getProviderName()).thenReturn("SMTP2GO");
        when(brevo.getProviderName()).thenReturn("BREVO");
        when(mailProvider.sendEmail(any(Email.class))).thenThrow(new MailProviderException(
                "allowance exhausted", MailProviderException.Reason.QUOTA_EXCEEDED));
        when(brevo.sendEmail(any(Email.class))).thenReturn("brevo-id");
        when(emailRepository.save(any(Email.class))).thenAnswer(i -> i.getArgument(0));
        EmailService service = new EmailService(emailRepository, new MailProviderChain(mailProvider, brevo));

        Email result = service.sendEmail(createTestEmail());

        assertThat(result.getStatus()).isEqualTo(Email.EmailStatus.SENT);
        assertThat(result.getExternalId()).isEqualTo("brevo-id");
        assertThat(result.getProvider()).isEqualTo("BREVO");
        assertThat(result.getErrorMessage()).contains("SMTP2GO").contains("allowance exhausted");
    }

    @Test
    void fallsBackWhenPrimaryIsUnavailable() throws MailProviderException {
        MailProvider brevo = mock(MailProvider.class);
        when(mailProvider.getProviderName()).thenReturn("SMTP2GO");
        when(brevo.getProviderName()).thenReturn("BREVO");
        when(mailProvider.sendEmail(any(Email.class))).thenThrow(new MailProviderException(
                "HTTP 503", MailProviderException.Reason.PROVIDER_UNAVAILABLE));
        when(brevo.sendEmail(any(Email.class))).thenReturn("brevo-id");
        when(emailRepository.save(any(Email.class))).thenAnswer(i -> i.getArgument(0));
        EmailService service = new EmailService(emailRepository, new MailProviderChain(mailProvider, brevo));

        assertThat(service.sendEmail(createTestEmail()).getProvider()).isEqualTo("BREVO");
    }

    @Test
    void doesNotFallBackWhenRecipientIsRejected() throws MailProviderException {
        MailProvider brevo = mock(MailProvider.class);
        when(mailProvider.getProviderName()).thenReturn("SMTP2GO");
        when(mailProvider.sendEmail(any(Email.class))).thenThrow(new MailProviderException(
                "unroutable domain", MailProviderException.Reason.RECIPIENT_REJECTED));
        ArgumentCaptor<Email> captor = ArgumentCaptor.forClass(Email.class);
        when(emailRepository.save(captor.capture())).thenAnswer(i -> i.getArgument(0));
        EmailService service = new EmailService(emailRepository, new MailProviderChain(mailProvider, brevo));

        assertThatThrownBy(() -> service.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class)
                .hasMessage("unroutable domain");
        verify(brevo, never()).sendEmail(any(Email.class));
        Email saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(Email.EmailStatus.FAILED);
        assertThat(saved.getProvider()).isEqualTo("SMTP2GO");
    }

    @Test
    void recordsBothErrorsWhenFallbackFailsToo() throws MailProviderException {
        MailProvider brevo = mock(MailProvider.class);
        when(mailProvider.getProviderName()).thenReturn("SMTP2GO");
        when(brevo.getProviderName()).thenReturn("BREVO");
        when(mailProvider.sendEmail(any(Email.class))).thenThrow(new MailProviderException(
                "HTTP 503", MailProviderException.Reason.PROVIDER_UNAVAILABLE));
        when(brevo.sendEmail(any(Email.class))).thenThrow(new MailProviderException(
                "HTTP 401", MailProviderException.Reason.PROVIDER_UNAVAILABLE));
        ArgumentCaptor<Email> captor = ArgumentCaptor.forClass(Email.class);
        when(emailRepository.save(captor.capture())).thenAnswer(i -> i.getArgument(0));
        EmailService service = new EmailService(emailRepository, new MailProviderChain(mailProvider, brevo));

        assertThatThrownBy(() -> service.sendEmail(createTestEmail()))
                .isInstanceOf(MailProviderException.class);
        Email saved = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(Email.EmailStatus.FAILED);
        assertThat(saved.getErrorMessage()).contains("SMTP2GO").contains("HTTP 503")
                .contains("BREVO").contains("HTTP 401");
    }

    @Test
    void testSendEmailSuccess() throws MailProviderException {
        Email email = createTestEmail();
        when(mailProvider.sendEmail(any(Email.class))).thenReturn("external-id-123");
        when(emailRepository.save(any(Email.class))).thenAnswer(i -> i.getArgument(0));

        Email result = emailService.sendEmail(email);

        assertThat(result.getStatus()).isEqualTo(Email.EmailStatus.SENT);
        assertThat(result.getExternalId()).isEqualTo("external-id-123");
        assertThat(result.getSentAt()).isNotNull();
        verify(emailRepository, times(2)).save(any(Email.class));
    }

    @Test
    void testSendEmailFailure() throws MailProviderException {
        Email email = createTestEmail();
        when(mailProvider.sendEmail(any(Email.class)))
                .thenThrow(new MailProviderException("Provider error"));
        when(emailRepository.save(any(Email.class))).thenAnswer(i -> i.getArgument(0));

        assertThatThrownBy(() -> emailService.sendEmail(email))
                .isInstanceOf(MailProviderException.class)
                .hasMessage("Provider error");

        ArgumentCaptor<Email> emailCaptor = ArgumentCaptor.forClass(Email.class);
        verify(emailRepository, times(2)).save(emailCaptor.capture());

        Email savedEmail = emailCaptor.getAllValues().get(1);
        assertThat(savedEmail.getStatus()).isEqualTo(Email.EmailStatus.FAILED);
        assertThat(savedEmail.getErrorMessage()).contains("Provider error");
        assertThat(savedEmail.getSentAt()).isNull();
    }

    @Test
    void testGetEmailById() {
        Email email = createTestEmail();
        email.setId(1L);
        when(emailRepository.findById(1L)).thenReturn(Optional.of(email));

        Email result = emailService.getEmailById(1L);

        assertThat(result).isEqualTo(email);
        verify(emailRepository).findById(1L);
    }

    @Test
    void testGetEmailByIdNotFound() {
        when(emailRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> emailService.getEmailById(1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Email not found");
    }

    @Test
    void testGetAllEmails() {
        List<Email> emails = Arrays.asList(createTestEmail(), createTestEmail());
        when(emailRepository.findAll()).thenReturn(emails);

        List<Email> result = emailService.getAllEmails();

        assertThat(result).hasSize(2);
        verify(emailRepository).findAll();
    }

    @Test
    void testGetEmailsByStatus() {
        List<Email> emails = Arrays.asList(createTestEmail());
        when(emailRepository.findByStatus(Email.EmailStatus.SENT)).thenReturn(emails);

        List<Email> result = emailService.getEmailsByStatus(Email.EmailStatus.SENT);

        assertThat(result).hasSize(1);
        verify(emailRepository).findByStatus(Email.EmailStatus.SENT);
    }

    @Test
    void testGetEmailsByRecipient() {
        List<Email> emails = Arrays.asList(createTestEmail());
        when(emailRepository.findByToEmail("test@example.com")).thenReturn(emails);

        List<Email> result = emailService.getEmailsByRecipient("test@example.com");

        assertThat(result).hasSize(1);
        verify(emailRepository).findByToEmail("test@example.com");
    }

    private Email createTestEmail() {
        return Email.builder()
                .fromEmail("sender@example.com")
                .fromName("Sender")
                .toEmail("recipient@example.com")
                .toName("Recipient")
                .subject("Test Subject")
                .htmlContent("<h1>Test</h1>")
                .status(Email.EmailStatus.PENDING)
                .build();
    }
}
