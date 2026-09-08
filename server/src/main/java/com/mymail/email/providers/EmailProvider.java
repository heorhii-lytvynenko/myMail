package com.mymail.email.providers;


import com.mymail.email.model.EmailMessage;

import java.util.List;

public interface EmailProvider extends EmailSender, EmailReceiver {
}