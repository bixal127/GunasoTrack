package com.gunasotrack.web;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.config.DemoDataSeeder;
import com.gunasotrack.user.RegistrationForm;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {

    private final UserService userService;
    private final boolean demoMode;

    public AuthController(UserService userService, @Value("${app.seed-demo-data}") boolean demoMode) {
        this.userService = userService;
        this.demoMode = demoMode;
    }

    @GetMapping("/login")
    public String login(Authentication auth, Model model) {
        if (isSignedIn(auth)) {
            return "redirect:/dashboard";
        }
        if (demoMode) {
            model.addAttribute("demoAccounts", DemoDataSeeder.DEMO_ACCOUNTS);
            model.addAttribute("demoPassword", DemoDataSeeder.DEMO_PASSWORD);
        }
        return "auth/login";
    }

    @GetMapping("/register")
    public String registerForm(Authentication auth, Model model) {
        if (isSignedIn(auth)) {
            return "redirect:/dashboard";
        }
        model.addAttribute("form", new RegistrationForm());
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("form") RegistrationForm form, BindingResult result,
                           RedirectAttributes redirect) {
        if (!result.hasFieldErrors("confirmPassword") && !form.passwordsMatch()) {
            result.rejectValue("confirmPassword", "mismatch", "The two passwords don't match.");
        }
        if (result.hasErrors()) {
            return "auth/register";
        }
        try {
            userService.registerCitizen(form);
        } catch (BusinessException e) {
            result.rejectValue("email", "taken", e.getMessage());
            return "auth/register";
        }
        redirect.addFlashAttribute("registeredEmail", User.normaliseEmail(form.getEmail()));
        return "redirect:/login?registered";
    }

    private static boolean isSignedIn(Authentication auth) {
        return auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken);
    }
}
